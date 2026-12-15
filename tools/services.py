# SPDX-License-Identifier: GPL-3.0-or-later
"""AIOS on-demand jobs for the experimental iPhone profile.

Applied to the two verified upstream v17 launchd sources in a private build
directory. Never touch a user data volume or alter activation policy here.
"""
from pathlib import Path


SPEECH = ("siriknowledged", "sirittsd", "corespeechd", "siriappintentsd")
PHONE = ("CommCenter", "CommCenterMobileHelper", "telephonyutilities.callservicesd", "imagent")
STAMP = "aios-iphone-17-1"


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
    labels = "".join(f'\t"com.apple.{job}",\n' for job in SPEECH + PHONE)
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
	return fmt.Sprintf("AIOS jobs account=%d/14 phone=%d/4 speech=%d/4",
		count(accountServiceLabels), count([]string{PHONE}), count([]string{SPEECH}))
}

'''
    for group, items in (("PHONE", PHONE), ("SPEECH", SPEECH)):
        report = report.replace("{" + group + "}", "{" + ", ".join(f'"com.apple.{i}"' for i in items) + "}")
    key = "func ensureOwnJobs(root string) error {"
    data = once(data, key, report + key)
    key = "\tif !ownJobs(root, lds) {"
    data = once(data, key, "\tfmt.Println(aiosJobReport(lds))\n" + key)
    key = "\tjob, ok := jobs[chronodKey].(map[string]any)"
    checks = '''	if got := aiosJobReport(jobs); got != "AIOS jobs account=14/14 phone=4/4 speech=4/4" {
		t.Errorf("restored job report %s", got)
	}
	partial := map[string]any{
		"a": map[string]any{"Label": "com.apple.akd", "MachServices": map[string]any{"a": true}},
		"b": map[string]any{"Label": "com.apple.akd", "MachServices": map[string]any{"b": true}},
		"c": map[string]any{"Label": "com.apple.CommCenter"},
		"d": map[string]any{"Label": "com.apple.corespeechd", "MachServices": map[string]any{"s": true}, "KeepAlive": true},
	}
	if got := aiosJobReport(partial); got != "AIOS jobs account=1/14 phone=0/4 speech=0/4" {
		t.Errorf("partial job report %s", got)
	}
'''
    tests = once(tests, key, checks + key)
    policy.write_text(data, encoding="utf-8", newline="\n")
    fixture.write_text(tests, encoding="utf-8", newline="\n")
