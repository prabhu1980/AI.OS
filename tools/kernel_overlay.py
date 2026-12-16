"""Add the AIOS QMUX character-device transport to the exact pinned iDroid kernel."""
from pathlib import Path


def apply(kernel_dir: Path):
    path = kernel_dir / "bsd.cpp"
    text = path.read_text(encoding="utf8")
    for key, before in [
        ('#include "torch.h"', '#include "aios_radio.h"\n'),
        ('  if (!strcmp(host_path, torch::kDevice))', '''
  if (aios_radio::channel(host_path)) {
    if (!identity::ios()) return Sys::fail(d::ENOENT_);
    return host(aios_radio::open_channel(path::root(), g_exe_path, host_path, lflags));
  }
'''),
        ('  if (r != 0 && errno == ENOENT && !strcmp(host_path, torch::kDevice))', '''
  if (r != 0 && errno == ENOENT && identity::ios() && aios_radio::channel(host_path)
      && aios_radio::carrier(g_exe_path)) {
    memset(&st, 0, sizeof st);
    st.st_mode = S_IFCHR | 0600;
    st.st_nlink = 1;
    st.st_ino = 0x5100 + aios_radio::channel(host_path);
    st.st_rdev = 0x5200 + aios_radio::channel(host_path);
    st.st_blksize = 4096;
    d::stat_from_linux(st, gp<d::stat64_>(out));
    return Sys::ok();
  }
'''),
        ('      if (!strcmp(hp, torch::kDevice)) {', '''
      if (aios_radio::channel(hp)) {
        if (!identity::ios() || !aios_radio::carrier(g_exe_path)) return Sys::fail(d::ENOENT_);
        return (amode & X_OK) ? Sys::fail(d::EACCES_) : Sys::ok();
      }
''')
    ]:
        if text.count(key) != 1:
            raise ValueError("Unexpected iDroid device dispatch at " + key)
        text = text.replace(key, before + key)
    path.write_text(text, encoding="utf8", newline="\n")
    iokit(kernel_dir / "iokit.cpp")


def iokit(path: Path):
    """Expose only the controller and transports AIOS implements to CommCenter.

    Register in the client's process, without adding a fake, booted cellular
    device to the global device tree. Never let the generic IOKit handler
    acknowledge an unimplemented request or dump modem payloads.
    """
    text = path.read_text(encoding="utf8")
    for key, before in [
        ('#include "wifi.h"', '''#include "aios_pci.h"
namespace idroid { extern char g_exe_path[1024]; }
'''),
        ('void load() {', '''
aios_pci::Interface radio_ports[aios_pci::kCount];
int radio_nodes[aios_pci::kCount] = {-1, -1, -1, -1};

int radio_index(int node) {
  if (node >= 0)
    for (int n = 0; n < aios_pci::kCount; ++n) if (radio_nodes[n] == node) return n;
  return -1;
}

void add_radio() {
  if (!identity::ios() || !aios_pci::available(path::root(), g_exe_path)) return;
  int parent = -1;
  uint64_t top = 0;
  for (size_t i = 0; i < g_nodes.size(); ++i) {
    const Node& n = g_nodes[i];
    if (n.cls == "AppleBasebandPCIControl" || n.cls == "AppleBasebandPCIInterface") return;
    if (n.cls == "IOResources" && parent < 0) parent = static_cast<int>(i);
    if (n.id > top) top = n.id;
  }
  if (parent < 0 || top > UINT64_MAX - aios_pci::kCount) return;
  auto str = [](const char* name) { Value v; v.t = Value::kString; v.s = name; return v; };
  for (int port = 0; port < aios_pci::kCount; ++port) {
    const auto& spec = aios_pci::services[port];
    Node n;
    n.name = spec.name;
    n.cls = spec.cls;
    n.chain = {n.cls, "IOService", "IORegistryEntry", "OSObject"};
    n.planes = 1;
    n.parent = parent;
    n.id = ++top;
    set_prop(n.props, "IOClass", str(spec.cls));
    set_prop(n.props, "IOProviderClass", str("IOResources"));
    set_prop(n.props, "IOUserClientClass", str(spec.client));
    if (spec.path) {
      set_prop(n.props, "ABPInterfaceProtocol", str(spec.name));
      set_prop(n.props, "ABPInterfaceUnit", make_num(0, 32));
    }
    if (!std::strcmp(spec.cls, "AppleBasebandPCIControl"))
      set_prop(n.props, "bootstage", make_num(3, 32));
    radio_nodes[port] = static_cast<int>(g_nodes.size());
    g_nodes[parent].children.push_back(radio_nodes[port]);
    g_nodes.push_back(std::move(n));
  }
}

'''),
        ('  ILOG(kLoad, "IOKit registry: %zu nodes"', '  add_radio();\n'),
        ('  g_conns.reset_after_fork();', '  for (auto& port : radio_ports) port.after_fork();\n'),
        ('    new (&g_nodes) std::vector<Node>();', '    for (auto& n : radio_nodes) n = -1;\n'),
        ('        release_fast_path(*conn);', '''        const int port = radio_index(conn->node);
        if (port >= 0) radio_ports[port].release(rq.kobj_data);
'''),
        ('      const uint64_t opened = g_conns.add(node, type);', '''      if (radio_index(node) >= 0 && (type || !aios_radio::carrier(g_exe_path))) {
        out.ret = kIOReturnUnsupported;
        return true;
      }
'''),
        ('      if (ool_in && ool_in_size && ool_in_size <= (64u << 20))', '''      const int port = conn ? radio_index(conn->node) : -1;
      if (port >= 0 && (async || ool_in || ool_in_size)) {
        out.ret = kIOReturnUnsupported;
        return true;
      }
'''),
        ('      const Connection cn = *conn;', '''      if (port >= 0) {
        if (ool_addr || ool_out || inband_out > 4096 || inband.size() > 4096) {
          out.ret = kIOReturnBadArgument;
          return true;
        }
        std::vector<uint8_t> response(inband_out);
        out.ret = radio_ports[port].call(aios_pci::services[port], path::root(), g_exe_path,
                                         rq.kobj_data, selector, inband.data(), inband.size(),
                                         response.data(), inband_out);
        if (!out.ret) {
          out.inband(response.data(), inband_out);
          out.u32(0);
          out.u64(0);
        }
        return true;
      }
'''),
    ]:
        if text.count(key) != 1:
            raise ValueError("Unexpected iDroid IOKit hook at " + key)
        text = text.replace(key, before + key)
    path.write_text(text, encoding="utf8", newline="\n")
    location_sysctl(path.parent / "bsd_sysctl.cpp")


def location_sysctl(path: Path):
    text = path.read_text(encoding="utf8")
    include = '#include "vm.h"\n'
    if text.count(include) != 1:
        raise ValueError("Unexpected sysctl includes")
    text = text.replace(include, include + '#include "path.h"\n#include "aios_location.h"\n', 1)
    key = '{"kern.hv_vmm_present", {0}, [] { return i32(identity::ios() && strcmp(g_exe_path, "/usr/sbin/bluetoothd") == 0); }},'
    added = '''
    // Fresh host GPS, readable by /usr/libexec/idroid-location. See kernel/aios_location.h.
    {"net.aios.location", {0}, [] {
      static aios_location::Published published;
      published = {};
      if (identity::ios() && aios_location::reader(g_exe_path))
        published = aios_location::read_file(idroid::path::root());
      return Value{T::kOpaque, nullptr, 0, &published, sizeof published};
    }},'''
    if text.count(key) != 1:
        raise ValueError("Unexpected location sysctl hook")
    path.write_text(text.replace(key, key + added, 1), encoding="utf8", newline="\n")
