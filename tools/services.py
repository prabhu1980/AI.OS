# SPDX-License-Identifier: GPL-3.0-or-later
"""AIOS on-demand jobs for the experimental iPhone profile.

Applied to the two verified upstream v17 launchd sources in a private build
directory. Never touch a user data volume or alter activation policy here.
"""
from pathlib import Path


SPEECH = ("siriknowledged", "sirittsd", "corespeechd", "siriappintentsd")
PHONE = ("CommCenter", "CommCenterMobileHelper", "telephonyutilities.callservicesd", "imagent")
# Game Center's XPC servers. They can start. They cannot sign in to Apple.
GAMES = ("gamed", "gamepolicyd")
STAMP = "aios-iphone-17-2"


def once(data, before, after):
    if data.count(before) != 1:
        raise ValueError("Unexpected service policy at " + before.strip())
    return data.replace(before, after)


def apply(fw: Path):
    policy = fw / "launchd.go"
    fixture = fw / "launchd_test.go"
    data = policy.read_text(encoding="utf-8")
    tests = fixture.read_text(encoding="utf-8")
    data = once(data, 'const launchdPruneVersion = "p1-2-v17\\n"',
                f'const launchdPruneVersion = "{STAMP}\\n"')
    labels = "".join(f'\t"com.apple.{job}",\n' for job in SPEECH + PHONE + GAMES)
    for label in labels.splitlines(keepends=True):
        data = once(data, label, "")
    # Same migration path as the account jobs. Restore from the original
    # launchd cache, drop eager startup and keep the original watch restrictions.
    for key in ("var launchdReenabledLabels = append([]string{\n",
                "var watchDisabledLabels = []string{\n"):
        data = once(data, key, key + labels)
    key = "onDemand := []string{\n"
    tests = once(tests, key, key + labels)
    # Use the cache already parsed by ensureOwnJobs on each iPhone cold boot.
    # Only aggregate counts leave fwprep. No dump of the guest's job dictionary.
    report = r'''func aiosJobReport(lds map[string]any) string {
	present := make(map[string]bool)
	for _, value := range lds {
		job, _ := value.(map[string]any)
		label, _ := job["Label"].(string)
		services, _ := job["MachServices"].(map[string]any)
		if len(services) != 0 && job["RunAtLoad"] == nil && job["KeepAlive"] == nil && job["LaunchEvents"] == nil {
			present[label] = true
		}
	}
	count := func(labels []string) int {
		n := 0
		for _, label := range labels {
			if present[label] {
				n++
			}
		}
		return n
	}
	return fmt.Sprintf("AIOS jobs account=%d/14 phone=%d/4 speech=%d/4 games=%d/2",
		count(accountServiceLabels), count([]string{PHONE}), count([]string{SPEECH}), count([]string{GAMES}))
}

'''
    for group, items in (("PHONE", PHONE), ("SPEECH", SPEECH), ("GAMES", GAMES)):
        report = report.replace("{" + group + "}", "{" + ", ".join(f'"com.apple.{i}"' for i in items) + "}")
    key = "func ensureOwnJobs(root string) error {"
    data = once(data, key, report + key)
    key = "\tif !ownJobs(root, lds) {"
    data = once(data, key, "\tfmt.Println(aiosJobReport(lds))\n" + key)
    key = "\tjob, ok := jobs[chronodKey].(map[string]any)"
    checks = '''	if got := aiosJobReport(jobs); got != "AIOS jobs account=14/14 phone=4/4 speech=4/4 games=2/2" {
		t.Errorf("restored job report %s", got)
	}
	partial := map[string]any{
		"a": map[string]any{"Label": "com.apple.akd", "MachServices": map[string]any{"a": true}},
		"b": map[string]any{"Label": "com.apple.akd", "MachServices": map[string]any{"b": true}},
		"c": map[string]any{"Label": "com.apple.CommCenter"},
		"d": map[string]any{"Label": "com.apple.corespeechd", "MachServices": map[string]any{"s": true}, "KeepAlive": true},
	}
	if got := aiosJobReport(partial); got != "AIOS jobs account=1/14 phone=0/4 speech=0/4 games=0/2" {
		t.Errorf("partial job report %s", got)
	}
'''
    tests = once(tests, key, checks + key)
    policy.write_text(data, encoding="utf-8", newline="\n")
    fixture.write_text(tests, encoding="utf-8", newline="\n")
    registry = fw / "registry.go"
    registry.write_text(enable_camera(virtual_baseband(registry.read_text(encoding="utf-8"))),
                        encoding="utf-8", newline="\n")


def enable_camera(data: str) -> str:
    """Advertise the upstream experimental camera nodes on the iPhone registry.

    The nodes are iDroid's. FirmwareLoaded means the shim is listed, not that a
    photo was taken. fairplayd, SEP attestation and a verified capture stay out.
    """
    key = "reg = buildRegistry(dt, false)"
    if data.count(key) != 1:
        raise ValueError("Unexpected camera registry switch")
    return data.replace(key, "reg = buildRegistry(dt, true) // AIOS experimental camera nodes", 1)


def virtual_baseband(data: str) -> str:
    """Keep a baseband node so cellular CommCenter can load, without Apple's firmware node.

    The original drop made launchd start the non-cellular job, which never opens QMUX.
    The replacement is a marker. It does not contain baseband firmware, an eUICC or a
    carrier personality. BBUpdater has nothing to personalize.
    """
    needle = "No modem either: without the baseband node"
    if data.count(needle) != 1 or data.count('drop(tree, "baseband")') != 1:
        raise ValueError("Unexpected baseband policy")
    start = data.rfind("//", 0, data.index(needle))
    end = data.index('drop(tree, "baseband")') + len('drop(tree, "baseband")')
    note = """// AIOS virtual baseband. The IPSW node is removed so BBUpdater has no Apple
\t// firmware personality to boot. A marker named baseband remains so launchd loads
\t// cellular CommCenter instead of the non-cellular job. There is no RF, no carrier
\t// registration, no eUICC and no baseband firmware. The kernel answers QMI on the
\t// virtual PCI modem. See kernel/aios_pci.h.
\taiosVirtualBaseband(tree, id)"""
    data = data[:start] + note + data[end:]
    marker = "func framebufferLayers()"
    if data.count(marker) != 1:
        raise ValueError("Unexpected registry layout")
    helper = '''// aiosVirtualBaseband publishes the marker consumed by launchd's baseband check.
// compatible "AIOS,virtual-baseband" is not an Apple modem. bootstage 3 means the
// virtual QMI modem is already online. It cannot place a carrier call.
func aiosVirtualBaseband(tree *regNode, id *ids) {
	var strip func(n *regNode)
	strip = func(n *regNode) {
		kept := n.children[:0]
		for _, c := range n.children {
			if c.name != "baseband" {
				kept = append(kept, c)
			}
		}
		n.children = kept
		for _, c := range n.children {
			strip(c)
		}
	}
	strip(tree)
	tree.children = append(tree.children, &regNode{
		name: "baseband", class: "AppleBaseband",
		chain: []string{"AppleBaseband", "IOService", "IORegistryEntry", "OSObject"},
		planes: 3, id: id.take(),
		props: vDict{
			{"IOClass", vStr("AppleBaseband")},
			{"device_type", vStr("baseband")},
			{"compatible", vStr("AIOS,virtual-baseband")},
			{"bootstage", vU32(3)},
			{"aios-simulated", vBool(true)},
		},
	})
}

'''
    return data.replace(marker, helper + marker, 1)
