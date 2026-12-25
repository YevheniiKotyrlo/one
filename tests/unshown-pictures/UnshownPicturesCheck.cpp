#include "core/resources.h"
#include "layout/layout.h"
#include "core/style/visual_style.h"

#include <cstdio>
#include <cstdlib>
#include <map>
#include <random>
#include <set>
#include <string>
#include <vector>

using namespace peach::resources;

// the parts of the engine the store asks, as they answer for elements laid out by react native
namespace peach_core_scene {
class SceneImports {};
class ScenePublisher {};
Table::Table(const Hooks& hooks) : hooks_(hooks) { slots_.resize(8); }
Table::~Table() = default;
}
namespace peach_layout {
bool usesCssLayout(int32_t) { return false; }
bool setReplacedSize(int32_t, double, double) { return false; }
const peach_block::InlineRect* replacedContent(int32_t) { return nullptr; }
}
namespace peach_style_store {
bool visualPixelatedImages(int) { return false; }
}
extern "C" {
peach_status peach_txn_begin(peach_core*, peach_surface, peach_txn**) { return PEACH_E_STATE; }
peach_status peach_txn_commit(peach_txn*) { return PEACH_E_STATE; }
void peach_txn_abandon(peach_txn*) {}
}

namespace {

void expect(bool holds, const std::string& what) {
  if (holds) return;
  std::fprintf(stderr, "failed: %s\n", what.c_str());
  std::exit(1);
}

struct Phone final : Host {
  peach_core_scene::Table nodes{{}};
  std::vector<peach_resource> loads, dropped, cancelled;
  int loadedEvents = 0;

  peach_core_scene::Table& table() override { return nodes; }
  bool slotLive(int) override { return true; }
  bool slotOnActiveSurface(int) override { return true; }
  peach_surface slotSurface(int) override { return 1; }
  peach_surface activeSurface() override { return 1; }
  peach_device deviceFor(peach_surface) override { return {}; }
  double timeFor(peach_surface) override { return 0; }
  bool hasObjectFit(int, uint32_t&) override { return false; }
  bool hasLoader() override { return true; }
  void loadResource(peach_resource id, std::string_view) override { loads.push_back(id); }
  peach_status onDecoded(Resource&, const uint8_t*, size_t) override { return PEACH_OK; }
  peach_status onEncoded(Resource&, const uint8_t*, size_t) override { return PEACH_OK; }
  void onDropped(peach_resource id) override { dropped.push_back(id); }
  void onSettled(peach_resource) override {}
  void onNodeSettled(int, peach_surface, const Resource&, bool, bool) override {}
  void onNodeFadeChanged(int) override {}
  void emitEvent(peach_surface, const peach_event& event) override {
    loadedEvents += event.type == PEACH_EVENT_RESOURCE_LOADED;
  }
  void relayout(peach_surface) override {}
  peach_status failNoMemory(const char*) override { return PEACH_E_NO_MEMORY; }
};

struct App {
  Phone phone;
  Store* store = create();

  explicit App(size_t bound = 0) {
    setCanceller(*store, [](void* user, peach_resource id) {
      static_cast<Phone*>(user)->cancelled.push_back(id);
    }, &phone);
    if (bound) keepUnshown(*store, phone, bound);
  }
  ~App() { destroy(store); }

  peach_resource ask(const std::string& address) {
    peach_resource id = 0;
    expect(createResource(*store, phone, address.data(), address.size(), &id) == PEACH_OK, "an address is taken");
    return id;
  }
  // an element that mounts with a picture, which its client lets go of once the element has it
  peach_resource mount(int slot, const std::string& address) {
    const auto id = ask(address);
    show(*store, phone, slot, id);
    releaseResource(*store, phone, id);
    return id;
  }
  void unmount(int slot) { retireNode(*store, phone, slot); }
  void load(peach_resource id, size_t bytes, uint32_t edge = 10) {
    find(*store, id)->bytes = bytes;
    expect(sized(*store, phone, id, edge, edge, 0) == PEACH_OK, "a load ends");
  }
  peach_resource seen(const std::string& address, size_t bytes) {
    const auto id = mount(0, address);
    load(id, bytes);
    unmount(0);
    return id;
  }
  bool has(peach_resource id) { return find(*store, id); }
};

void withoutABound() {
  App app;
  const auto first = app.seen("a", 10);
  expect(!app.has(first), "without a bound a picture goes with its last element");
  app.mount(0, "a");
  expect(app.phone.loads.size() == 2, "without a bound a picture that comes back loads again");
}

void comesBack() {
  App app(100);
  const auto id = app.seen("a", 10);
  expect(app.has(id), "a picture nothing shows stays within the bound");
  const int events = app.phone.loadedEvents;
  expect(app.mount(0, "a") == id, "its address finds it");
  expect(app.phone.loads.size() == 1, "one that comes back is not loaded again");
  expect(app.phone.loadedEvents == events + 1, "its element hears that it loaded");
  app.unmount(0);
  show(*app.store, app.phone, 1, id);
  expect(shown(*app.store, 1) == id, "an id let go of before shows it");
  keepUnshown(*app.store, app.phone, 0);
  expect(app.has(id), "one an element shows stays whatever the bound");
  app.unmount(1);
  expect(!app.has(id) && app.phone.dropped.size() == 1, "and goes with that element once nothing may stay");
}

void theOldestLeaveFirst() {
  App app(30);
  const auto a = app.seen("a", 10), b = app.seen("b", 10), c = app.seen("c", 10);
  app.mount(0, "a");
  app.unmount(0);
  const auto d = app.seen("d", 10);
  expect(app.has(a) && !app.has(b) && app.has(c) && app.has(d), "the one let go of first leaves first");
  const auto large = app.seen("large", 31);
  expect(!app.has(large), "one larger than the bound is not kept");
  expect(app.has(a) && app.has(c) && app.has(d), "and takes no other with it");
  const auto held = app.ask("c");
  keepUnshown(*app.store, app.phone, 0);
  expect(!app.has(a) && !app.has(d), "a bound of none lets the unshown go");
  expect(app.has(held), "and none a client holds");
}

void whatIsNotKept() {
  App app(100);
  expect(!app.has(app.seen("unsized", 0)), "one whose host gives no size goes");
  const auto failed = app.mount(0, "failed");
  app.load(failed, 10, 0);
  app.unmount(0);
  expect(!app.has(failed), "one that failed goes, so that it is asked for again");
  const auto loading = app.mount(0, "loading");
  app.unmount(0);
  expect(!app.has(loading) && app.phone.cancelled == std::vector{loading}, "a load nothing waits for is cancelled");
}

void anyOrder() {
  constexpr int kSlots = 6;
  for (uint32_t seed = 0; seed < 20000; ++seed) {
    std::mt19937 random(seed);
    const auto below = [&](uint32_t count) { return random() % count; };
    App app(below(60));
    std::map<int, peach_resource> elements;
    std::multiset<peach_resource> clients;
    for (int step = 0; step < 40; ++step) {
      const int slot = below(kSlots);
      const std::string address(1, static_cast<char>('a' + below(9)));
      switch (below(5)) {
        case 0: elements[slot] = app.mount(slot, address); break;
        case 1: app.unmount(slot); elements.erase(slot); break;
        case 2: clients.insert(app.ask(address)); break;
        case 3:
          if (clients.empty()) break;
          releaseResource(*app.store, app.phone, *clients.begin());
          clients.erase(clients.begin());
          break;
        case 4: keepUnshown(*app.store, app.phone, below(60)); break;
      }
      for (const auto& [at, id] : elements) {
        auto* resource = find(*app.store, id);
        expect(resource, "a picture an element shows is there, seed " + std::to_string(seed));
        if (resource->state == Resource::loading && !below(3)) app.load(id, below(4) * 10, below(5) * 10);
      }
      for (const auto id : clients) expect(app.has(id), "one a client holds is there, seed " + std::to_string(seed));
    }
    for (int slot = 0; slot < kSlots; ++slot) app.unmount(slot);
    for (const auto id : clients) releaseResource(*app.store, app.phone, id);
    keepUnshown(*app.store, app.phone, 0);
    const std::set<peach_resource> once(app.phone.dropped.begin(), app.phone.dropped.end());
    expect(once.size() == app.phone.dropped.size(), "each is dropped once, seed " + std::to_string(seed));
    const auto made = app.ask("one more");
    expect(once.size() == made - 1, "and none is left, seed " + std::to_string(seed));
  }
}

}  // namespace

int main() {
  withoutABound();
  comesBack();
  theOldestLeaveFirst();
  whatIsNotKept();
  anyOrder();
  std::puts("unshown pictures: ok");
}
