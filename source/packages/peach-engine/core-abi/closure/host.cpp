#include "peach_core_closure.h"
#include "peach_core_closure_fields.h"
#include "peach_core_gesture.h"
#include "../input/surface.h"
#include <array>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <source_location>

#if !defined(PEACH_CORE_GPU)
extern "C" int peach_frame_graphite_submit() { return 0; }
extern "C" int peach_frame_graphite_outstanding() { return 0; }
#endif

#if defined(PEACH_CLOSURE_LOCAL_HOST) && !defined(PEACH_HOST_NO_JS)
#include <emscripten/emscripten.h>

extern "C" double peach_host_invoke(const char* name, const double*, int) {
  if (std::strcmp(name, "peach_host_now") == 0) return emscripten_get_now();
  std::fprintf(stderr, "unexpected core import: %s\n", name);
  std::abort();
}
#endif

#if defined(__APPLE__)
#include <TargetConditionals.h>
#endif

// the desktop harness: the abi contract, then the input replays the parity scripts drive
#if !defined(__EMSCRIPTEN__) && !TARGET_OS_IPHONE && !defined(__ANDROID__)
#include "../core/core.h"
#include "../peach_core_mount.h"
#include "../../native/core/style/cascade/rule_set.h"
#include "../../native/core/style/style_entries.h"
#include <algorithm>
#include <array>
#include <bit>
#include <string>
#include <string_view>
#include <variant>
#include <vector>

static void check(bool value, std::source_location location = std::source_location::current()) {
  if (!value) { std::fprintf(stderr, "abi contract failed at line %u\n", location.line()); std::exit(1); }
}

using SheetWords = std::vector<uint32_t>;
struct SheetDeclaration { std::string_view property; std::variant<std::string_view, double> value; };

// the compiled sheet of `::-webkit-slider-thumb { ... }`, whose values are a word or a number of pixels
static SheetWords sliderThumbSheet(std::initializer_list<SheetDeclaration> values) {
  using namespace peach::css;
  SheetWords atoms, tokens, declarations;
  uint32_t atomCount = 0;
  const auto atom = [&](std::string_view value) {
    atoms.push_back(value.size());
    const size_t at = atoms.size();
    atoms.resize(at + (value.size() + 3) / 4);
    std::memcpy(atoms.data() + at, value.data(), value.size());
    return ++atomCount;
  };
  uint32_t count = 0;
  for (const auto& [property, value] : values) {
    if (const auto* word = std::get_if<std::string_view>(&value)) {
      const auto ident = atom(*word);
      tokens.insert(tokens.end(), {uint32_t(TokenKind::Ident), ident, 0, 0, ident});
    } else {
      const auto bits = std::bit_cast<uint64_t>(std::get<double>(value));
      tokens.insert(tokens.end(), {uint32_t(TokenKind::Dimension), atom("px"), uint32_t(bits), uint32_t(bits >> 32), 0});
    }
    declarations.insert(declarations.end(), {0, atom(property), count++, 1});
  }
  SheetWords selector(16);
  selector[1] = selector[6] = 1;
  const SheetWords block{0, count}, order{0, 0, 0, 0, 0, 0, 0},
      code{uint32_t(SelectorOp::PseudoElement), uint32_t(GeneratedPseudo::SliderThumb), 0, 0, 0};
  const std::pair<uint32_t, const SheetWords&> sections[] = {{1, atoms}, {2, tokens}, {3, declarations},
      {4, block}, {5, code}, {6, selector}, {9, order}};
  SheetWords words{0x53534350, 1, 0, uint32_t(std::size(sections))};
  uint32_t offset = (words.size() + std::size(sections) * 3) * 4;
  for (const auto& [kind, content] : sections) {
    words.insert(words.end(), {kind, offset, uint32_t(content.size() * 4)});
    offset += content.size() * 4;
  }
  for (const auto& [kind, content] : sections) words.insert(words.end(), content.begin(), content.end());
  return words;
}

// a restyle names each control whose tint, appearance, line height or slider thumb it changed, and no other node
static void controlStyles() {
  using Texts = std::initializer_list<std::pair<std::string_view, std::string_view>>;
  peach_core* core = nullptr;
  check(peach_core_create(nullptr, &core) == PEACH_OK);
  peach_device device{};
  device.width = 320; device.height = 240; device.scale = 2;
  peach_surface surface;
  check(peach_surface_create(core, &device, &surface) == PEACH_OK);
  peach_txn* txn;
  std::string record;
  const auto word = [&](uint32_t value) { record.append(reinterpret_cast<const char*>(&value), sizeof value); };
  const auto text = [&](std::string_view value) { word(value.size()); record += value; };
  const auto written = [&](peach_node node) {
    check(peach_txn_css_element(txn, node, reinterpret_cast<const uint8_t*>(record.data()), record.size()) == PEACH_OK);
    record.clear();
  };
  const auto styled = [&](Texts style) {
    word(style.size());
    for (const auto& [name, value] : style) { text(name); word(0); text(value); }
  };
  const auto element = [&](peach_node parent, std::string_view type, Texts style, std::string_view tag = "input") {
    peach_node node;
    check(peach_txn_create(txn, PEACH_NODE_BOX, &node) == PEACH_OK);
    if (parent) check(peach_txn_insert(txn, parent, node, PEACH_NODE_NONE) == PEACH_OK);
    word(1 | 8 | 16);  // tag, attributes and inline declarations in the css element record
    text(type.empty() ? "div" : tag);
    word(type.empty() ? 0 : 1);
    if (!type.empty()) { text("type"); text(type); }
    styled(style);
    written(node);
    return node;
  };
  const auto named = [&](const auto& change) {
    check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
    change();
    check(peach_txn_commit(txn) == PEACH_OK);
    std::vector<peach_node> nodes;
    peach_event events[32];
    for (size_t count; (count = peach_core_drain_events(core, events, 32));)
      for (size_t index = 0; index < count; ++index)
        if (events[index].type == PEACH_EVENT_CONTROL_STYLE) nodes.push_back(events[index].node);
    std::ranges::sort(nodes);
    return nodes;
  };
  const auto restyled = [&](peach_node node, Texts style) {
    return named([&] {
      word(16);
      styled(style);
      written(node);
    });
  };
  const auto sheet = [&](peach_css_sheet_op op, std::initializer_list<SheetDeclaration> thumb = {}) {
    return named([&] {
      const auto words = sliderThumbSheet(thumb);
      const bool removed = op == PEACH_CSS_SHEET_REMOVE;
      check(peach_txn_css_sheet(txn, op, 1, 0, removed ? nullptr : reinterpret_cast<const uint8_t*>(words.data()),
          removed ? 0 : words.size() * 4) == PEACH_OK);
    });
  };
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  const auto form = element(PEACH_NODE_NONE, {}, {{"accent-color", "teal"}});
  check(peach_surface_set_root(core, surface, form) == PEACH_OK);
  const auto box = element(form, "checkbox", {}), range = element(form, "range", {});
  element(form, "checkbox", {{"accent-color", "gold"}});
  element(form, {}, {});
  check(peach_txn_commit(txn) == PEACH_OK);
  std::vector<peach_node> both{box, range};
  std::ranges::sort(both);
  check(restyled(form, {{"accent-color", "teal"}, {"color", "gold"}}).empty());
  check(restyled(form, {{"accent-color", "crimson"}}) == both);
  check(restyled(box, {{"appearance", "none"}}) == std::vector<peach_node>{box});
  check(restyled(form, {}) == both);

  const std::vector<peach_node> slider{range};
  std::array<double, PEACH_SLIDER_THUMB_VALUES> thumb;
  // a range that keeps its own appearance keeps the platform's thumb
  check(!peach_node_slider_thumb(core, range, thumb.data()));
  check(sheet(PEACH_CSS_SHEET_ADD, {{"appearance", "none"}, {"width", 48.0}}).empty());
  check(!peach_node_slider_thumb(core, range, thumb.data()));
  check(sheet(PEACH_CSS_SHEET_REMOVE).empty());
  check(restyled(range, {{"appearance", "none"}}) == slider);
  check(!peach_node_slider_thumb(core, range, thumb.data()));
  check(sheet(PEACH_CSS_SHEET_ADD, {{"appearance", "none"}, {"width", 48.0}, {"height", 24.0},
      {"border-radius", 40.0}, {"background-color", "red"}}) == slider);
  check(peach_node_slider_thumb(core, range, thumb.data()) && thumb == std::array{48.0, 24.0, 12.0, 12.0, 0.0, double(0xffff0000), 0.0});
  check(sheet(PEACH_CSS_SHEET_REPLACE, {{"appearance", "none"}, {"border-style", "solid"}, {"border-width", 2.0},
      {"border-color", "blue"}}) == slider);
  check(peach_node_slider_thumb(core, range, thumb.data()) && thumb == std::array{0.0, 0.0, 0.0, 0.0, 2.0, 0.0, double(0xff0000ff)});
  check(restyled(form, {{"color", "gold"}}).empty());
  // without appearance: none on the thumb itself it stays the platform's
  check(sheet(PEACH_CSS_SHEET_REPLACE, {{"width", 48.0}}) == slider);
  check(!peach_node_slider_thumb(core, range, thumb.data()));
  check(sheet(PEACH_CSS_SHEET_REPLACE, {{"appearance", "none"}, {"width", 48.0}}) == slider);
  check(peach_node_slider_thumb(core, range, thumb.data()));
  check(restyled(range, {}) == slider);
  check(!peach_node_slider_thumb(core, range, thumb.data()));
  check(sheet(PEACH_CSS_SHEET_REMOVE).empty());

  // a textarea is told its line height too, and no other control has one
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  const auto note = element(form, "textarea", {}, "textarea");
  check(peach_txn_commit(txn) == PEACH_OK);
  check(restyled(form, {{"line-height", "30px"}}) == std::vector<peach_node>{note});
  check(restyled(form, {{"line-height", "30px"}, {"color", "gold"}}).empty());
  peach_core_destroy(core);
}

static void contract() {
  peach_core* core = nullptr;
  check(peach_core_create(nullptr, &core) == PEACH_OK);
  check(peach_core_extension("closure-v1") == 1);
  check(peach_core_extension("unknown") == 0);
  peach_surface surface;
  peach_device device{};
  device.width = 320; device.height = 240; device.scale = 2;
  const auto created = peach_surface_create(core, &device, &surface);
  if (created != PEACH_OK) std::fprintf(stderr, "surface create status %d\n", created);
  check(created == PEACH_OK);
  peach_txn* txn;
  peach_txn* second;
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  check(peach_txn_begin(core, surface, &second) == PEACH_E_STATE);
  peach_node root, abandoned, child;
  check(peach_txn_create(txn, PEACH_NODE_BOX, &root) == PEACH_OK);
  check(peach_txn_create(txn, PEACH_NODE_BOX, &abandoned) == PEACH_OK);
  check(peach_surface_set_root(core, surface, root) == PEACH_OK);
  check(peach_txn_observe(txn, root, PEACH_CLOSURE_FRAME) == PEACH_OK);
  check(peach_txn_commit(txn) == PEACH_OK);
  peach_rect frame;
  check(peach_node_frame(core, abandoned, &frame) == PEACH_E_STALE_HANDLE);
  check(!peach_core_impl::live(core, -1));
  check(!peach_core_impl::live(core, peach_core_impl::capacity(core)));
  check(!peach_core_impl::live(core, peach_core_impl::slotOf(core, abandoned)));
  check(!peach_core_impl::surfaceOwns(core, -1));
  check(!peach_core_impl::surfaceOwns(core, peach_core_impl::capacity(core)));
  check(peach_core_impl::live(core, peach_core_impl::slotOf(core, root)));
  check(peach_core_impl::surfaceOwns(core, peach_core_impl::slotOf(core, root)));
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  check(peach_txn_create(txn, PEACH_NODE_BOX, &child) == PEACH_OK);
  check(static_cast<uint32_t>(child) == static_cast<uint32_t>(abandoned) && child != abandoned);
  check(peach_txn_insert(txn, root, child, 0) == PEACH_OK);
  check(peach_txn_observe(txn, child, PEACH_CLOSURE_FRAME) == PEACH_OK);
  peach_closure_style_entry entry{PEACH_FIELD_width, 1, {20, 0, 0, 0}};
  check(peach_txn_set_style(txn, child, reinterpret_cast<const uint8_t*>(&entry), sizeof entry) == PEACH_OK);
  check(peach_txn_commit(txn) == PEACH_OK);
  check(peach_node_frame(core, child, &frame) == PEACH_OK && frame.width == 20);
  check(peach_core_frame(core, surface, 0) == PEACH_OK);
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  entry.value[0] = 100;
  check(peach_txn_set_style(txn, child, reinterpret_cast<const uint8_t*>(&entry), sizeof entry) == PEACH_OK);
  check(peach_txn_insert(txn, child, root, 0) == PEACH_OK);
  check(peach_txn_commit(txn) == PEACH_E_STATE);
  check(peach_node_frame(core, child, &frame) == PEACH_OK && frame.width == 20);
  peach_txn_abandon(txn);
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  entry.field = UINT32_MAX;
  check(peach_txn_set_style(txn, child, reinterpret_cast<const uint8_t*>(&entry), sizeof entry) == PEACH_E_SCHEMA);
  check(peach_txn_set_style(txn, child, reinterpret_cast<const uint8_t*>(&entry), sizeof entry - 1) == PEACH_E_SCHEMA);
  peach_txn_abandon(txn);
  peach_core_destroy(core);
  // touch delivery under a tap: the touch phases the observing root receives
  // as letters, then '+' when the tap ended
  const auto delivered = [&](peach_personality personality, peach_toggle cancels, peach_toggle delays_began,
                             double drag) {
    peach_core* core = nullptr;
    check(peach_core_create(nullptr, &core) == PEACH_OK);
    peach_device device{};
    device.personality = personality;
    device.width = 320; device.height = 240; device.scale = 1;
    peach_surface surface;
    check(peach_surface_create(core, &device, &surface) == PEACH_OK);
    peach_txn* txn;
    check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
    peach_node root, button;
    check(peach_txn_create(txn, PEACH_NODE_BOX, &root) == PEACH_OK);
    check(peach_txn_create(txn, PEACH_NODE_BOX, &button) == PEACH_OK);
    check(peach_surface_set_root(core, surface, root) == PEACH_OK);
    check(peach_txn_insert(txn, root, button, 0) == PEACH_OK);
    const peach_closure_style_entry style[] = {
        {PEACH_FIELD_width, 1, {320, 0, 0, 0}}, {PEACH_FIELD_height, 1, {240, 0, 0, 0}}};
    const peach_closure_style_entry square[] = {
        {PEACH_FIELD_width, 1, {100, 0, 0, 0}}, {PEACH_FIELD_height, 1, {100, 0, 0, 0}}};
    check(peach_txn_set_style(txn, root, reinterpret_cast<const uint8_t*>(style), sizeof style) == PEACH_OK);
    check(peach_txn_set_style(txn, button, reinterpret_cast<const uint8_t*>(square), sizeof square) == PEACH_OK);
    check(peach_txn_observe(txn, root, PEACH_CLOSURE_TOUCH) == PEACH_OK);
    peach_recognizer_desc tap{};
    tap.kind = PEACH_RECOGNIZER_TAP;
    tap.cancels_touches_in_view = cancels;
    tap.delays_touches_began = delays_began;
    tap.tap.set = PEACH_TAP_MAX_DIST;
    tap.tap.max_dist = 10;
    peach_recognizer recognizer;
    check(peach_txn_add_recognizer(txn, button, &tap, &recognizer) == PEACH_OK);
    check(peach_txn_commit(txn) == PEACH_OK);
    check(peach_core_frame(core, surface, 0) == PEACH_OK);
    check(peach_input_pointer(core, surface, PEACH_POINTER_DOWN, 1, 50, 50, 10) == PEACH_OK);
    if (drag) check(peach_input_pointer(core, surface, PEACH_POINTER_MOVE, 1, 50 + drag, 50, 20) == PEACH_OK);
    check(peach_input_pointer(core, surface, PEACH_POINTER_UP, 1, 50 + drag, 50, 30) == PEACH_OK);
    check(peach_core_frame(core, surface, 40) == PEACH_OK);
    std::string out;
    peach_event events[32];
    for (size_t count; (count = peach_core_drain_events(core, events, 32));)
      for (size_t index = 0; index < count; ++index) {
        const peach_event& event = events[index];
        if (event.type == PEACH_EVENT_TOUCH) out += "BMECS"[event.data.touch.phase];
        if (event.type == PEACH_EVENT_GESTURE && event.data.gesture.state == PEACH_GESTURE_ENDED &&
            event.data.gesture.recognizer == recognizer)
          out += '+';
      }
    peach_core_destroy(core);
    return out;
  };
  check(delivered(PEACH_PERSONALITY_IOS, PEACH_TOGGLE_DEFAULT, PEACH_TOGGLE_DEFAULT, 0) == "B+C");
  check(delivered(PEACH_PERSONALITY_ANDROID, PEACH_TOGGLE_DEFAULT, PEACH_TOGGLE_DEFAULT, 0) == "B+C");
  check(delivered(PEACH_PERSONALITY_IOS, PEACH_TOGGLE_OFF, PEACH_TOGGLE_DEFAULT, 0) == "B+E");
  check(delivered(PEACH_PERSONALITY_IOS, PEACH_TOGGLE_DEFAULT, PEACH_TOGGLE_ON, 0) == "+");
  check(delivered(PEACH_PERSONALITY_IOS, PEACH_TOGGLE_DEFAULT, PEACH_TOGGLE_DEFAULT, 40) == "BME");

  device.personality = PEACH_PERSONALITY_IOS;
  check(peach_core_create(nullptr, &core) == PEACH_OK);
  check(peach_surface_create(core, &device, &surface) == PEACH_OK);
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  using Styles = std::vector<std::pair<std::string_view, std::string_view>>;
  const auto cssStyle = [&](peach_node node, const Styles& declarations) {
    std::vector<uint8_t> record;
    const auto word = [&](uint32_t value) {
      const auto* bytes = reinterpret_cast<const uint8_t*>(&value);
      record.insert(record.end(), bytes, bytes + sizeof(value));
    };
    const auto text = [&](std::string_view value) {
      word(value.size());
      record.insert(record.end(), value.begin(), value.end());
    };
    word(1 | 16);  // tag and inline declarations in the css element record
    text("div");
    word(declarations.size());
    for (const auto& [name, value] : declarations) { text(name); word(0); text(value); }
    check(peach_txn_css_element(txn, node, record.data(), record.size()) == PEACH_OK);
  };
  const auto cssNode = [&](peach_node_kind kind, peach_node parent, const Styles& declarations) {
    peach_node node;
    check(peach_txn_create(txn, kind, &node) == PEACH_OK);
    if (parent) check(peach_txn_insert(txn, parent, node, PEACH_NODE_NONE) == PEACH_OK);
    cssStyle(node, declarations);
    return node;
  };
  root = cssNode(PEACH_NODE_BOX, PEACH_NODE_NONE, {{"width", "320px"}, {"height", "240px"}});
  check(peach_surface_set_root(core, surface, root) == PEACH_OK);
  const auto scroll = cssNode(PEACH_NODE_SCROLL, root, {{"width", "320px"}, {"height", "240px"}});
  const auto content = cssNode(PEACH_NODE_BOX, scroll, {{"width", "320px"}, {"height", "480px"}});
  const auto bar = cssNode(PEACH_NODE_BOX, root, {{"position", "absolute"}, {"top", "180px"},
      {"width", "320px"}, {"height", "60px"}, {"z-index", "100"}, {"pointer-events", "none"}});
  const auto tab = cssNode(PEACH_NODE_BOX, bar, {{"width", "120px"}, {"height", "60px"},
      {"pointer-events", "auto"}});
  check(peach_txn_commit(txn) == PEACH_OK);
  check(peach_core_scroll_to(core, scroll, 0, 120, 0) == PEACH_OK);
  check(peach_core_frame(core, surface, 0) == PEACH_OK);
  check(peach_mount_hit_test(core, surface, 40, 200) == tab);
  check(peach_mount_hit_test(core, surface, 200, 200) == content);
  const size_t cssSize = peach_node_computed_style(core, tab, nullptr, 0);
  std::vector<peach_style_entry> style(cssSize / sizeof(peach_style_entry));
  peach_node_computed_style(core, tab, reinterpret_cast<uint8_t*>(style.data()), cssSize);
  bool autoPointer = false;
  for (size_t at = 0; at < style.size(); at += peach_style_store::styleSpan(&style[at], style.size() - at)) {
    if (style[at].field == PEACH_FIELD_pointerEvents)
      autoPointer = style[at].value[0] == PEACH_ENUM_pointerEvents_auto;
  }
  check(autoPointer);
  peach_core_destroy(core);

  // the width a box's content gives it: each box's place in its parent and its size, as Chromium, Firefox and
  // WebKit lay the page out. a word is a float 10 px high
  struct Box {
    size_t depth;
    Styles style;
    std::array<double, 4> frame;
    std::vector<std::string_view> words = {};
  };
  check(peach_core_create(nullptr, &core) == PEACH_OK);
  check(peach_surface_create(core, &device, &surface) == PEACH_OK);
  const auto stand = [&](const std::vector<peach_node>& nodes, const std::vector<Box>& boxes,
                         std::source_location location = std::source_location::current()) {
    check(peach_txn_commit(txn) == PEACH_OK);
    check(peach_core_frame(core, surface, 0) == PEACH_OK);
    for (size_t at = 0; at < nodes.size(); ++at) {
      peach_rect laid;
      check(peach_node_frame(core, nodes[at], &laid) == PEACH_OK);
      check(std::array<double, 4>{laid.x, laid.y, laid.width, laid.height} == boxes[at].frame, location);
    }
  };
  const auto lays = [&](const std::vector<Box>& boxes,
                        std::source_location location = std::source_location::current()) {
    check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
    std::vector<peach_node> path, nodes;
    for (const auto& box : boxes) {
      path.resize(box.depth);
      auto style = box.style;
      if (!box.words.empty()) style.push_back({"display", "flow-root"});
      path.push_back(cssNode(PEACH_NODE_BOX, box.depth ? path.back() : PEACH_NODE_NONE, style));
      check(peach_txn_observe(txn, path.back(), PEACH_CLOSURE_FRAME) == PEACH_OK);
      for (const auto word : box.words)
        cssNode(PEACH_NODE_BOX, path.back(), {{"float", "left"}, {"width", word}, {"height", "10px"}});
      nodes.push_back(path.back());
    }
    check(peach_surface_set_root(core, surface, nodes.front()) == PEACH_OK);
    stand(nodes, boxes, location);
    return nodes;
  };
  // a content width on a column's item
  lays({{0, {{"display", "flex"}, {"flex-direction", "column"}, {"width", "200px"}}, {0, 0, 200, 40}},
        {1, {{"width", "max-content"}}, {0, 0, 90, 10}, {"30px", "60px"}},
        {1, {{"width", "min-content"}}, {0, 10, 60, 20}, {"30px", "60px"}},
        {1, {{"width", "fit-content"}}, {0, 30, 90, 10}, {"30px", "60px"}}});
  // a row whose items do not shrink below their min-width
  lays({{0, {{"display", "flex"}, {"width", "100px"}}, {0, 0, 100, 10}},
        {1, {{"display", "flex"}}, {0, 0, 160, 10}},
        {2, {{"min-width", "80px"}, {"height", "10px"}, {"flex-shrink", "0"}}, {0, 0, 80, 10}},
        {2, {{"min-width", "80px"}, {"height", "10px"}, {"flex-shrink", "0"}}, {80, 0, 80, 10}}});
  // a min-width that the content gives
  lays({{0, {{"display", "flex"}, {"width", "60px"}}, {0, 0, 60, 10}},
        {1, {{"min-width", "max-content"}}, {0, 0, 90, 10}, {"30px", "60px"}},
        {1, {{"width", "20px"}, {"height", "10px"}, {"flex-shrink", "0"}}, {90, 0, 20, 10}}});
  // a row that wraps breaks where its items' content stops fitting
  lays({{0, {{"display", "flex"}, {"flex-wrap", "wrap"}, {"width", "100px"}}, {0, 0, 100, 20}},
        {1, {{"flex", "1 1 0"}}, {0, 0, 100, 10}, {"70px"}},
        {1, {{"flex", "1 1 0"}}, {0, 10, 100, 10}, {"70px"}}});
  // and where the base size of its one flexible item does
  lays({{0, {{"display", "flex"}, {"flex-wrap", "wrap"}, {"width", "100px"}}, {0, 0, 100, 20}},
        {1, {{"flex", "1 1 80px"}, {"min-width", "0"}}, {0, 0, 100, 10}, {"10px"}},
        {1, {{"width", "40px"}, {"height", "10px"}, {"flex-shrink", "0"}}, {0, 10, 40, 10}}});
  // an item of a row that wraps takes no height from it
  lays({{0, {{"display", "flex"}, {"flex-wrap", "wrap"}, {"width", "100px"}, {"height", "40px"}}, {0, 0, 100, 40}},
        {1, {{"display", "block"}}, {0, 0, 0, 40}},
        {2, {{"height", "100%"}, {"aspect-ratio", "1"}}, {0, 0, 40, 40}}});
  // a row that wraps is no narrower than its widest item, whatever the others take
  lays({{0, {{"display", "flex"}, {"width", "100px"}}, {0, 0, 100, 20}},
        {1, {{"display", "flex"}, {"flex-wrap", "wrap"}}, {0, 0, 100, 20}},
        {2, {{"width", "40px"}, {"height", "10px"}}, {0, 0, 40, 10}},
        {2, {{"width", "40px"}, {"height", "10px"}}, {40, 0, 40, 10}},
        {2, {{"width", "40px"}, {"height", "10px"}}, {0, 10, 40, 10}}});
  // a row that takes what fits is no wider than the room, what stands beside its text counted
  lays({{0, {{"display", "flex"}, {"flex-direction", "column"}, {"align-items", "flex-start"}, {"width", "100px"}},
         {0, 0, 100, 30}},
        {1, {{"display", "flex"}, {"width", "fit-content"}}, {0, 0, 100, 30}},
        {2, {{"width", "20px"}, {"height", "10px"}, {"flex-shrink", "0"}}, {0, 0, 20, 10}},
        {2, {}, {20, 0, 80, 30}, {"50px", "50px", "50px"}}});
  // a flex box in a block
  lays({{0, {{"display", "block"}, {"position", "relative"}, {"width", "100px"}}, {0, 0, 100, 20}},
        {1, {{"display", "flex"}, {"width", "min-content"}}, {0, 0, 50, 20}},
        {2, {}, {0, 0, 50, 20}, {"50px", "30px"}},
        {1, {{"display", "flex"}, {"position", "absolute"}}, {0, 20, 100, 20}},
        {2, {}, {0, 0, 100, 20}, {"50px", "50px", "50px"}}});
  // and in a grid, whose column takes its least width
  lays({{0, {{"display", "grid"}, {"grid-template-columns", "1fr"}, {"width", "100px"}}, {0, 0, 100, 20}},
        {1, {{"display", "flex"}}, {0, 0, 100, 20}},
        {2, {}, {0, 0, 100, 20}, {"50px", "50px", "50px"}}});
  // a content width on a grid's item
  lays({{0, {{"display", "grid"}, {"grid-template-columns", "min-content 1fr"}, {"width", "100px"}}, {0, 0, 100, 10}},
        {1, {{"min-width", "max-content"}}, {0, 0, 60, 10}, {"30px", "30px"}},
        {1, {{"height", "10px"}}, {60, 0, 40, 10}}});
  // an absolute box is as wide as its containing block lets it be, not its flex container
  lays({{0, {{"display", "block"}, {"position", "relative"}, {"width", "100px"}}, {0, 0, 100, 10}},
        {1, {{"display", "flex"}, {"width", "60px"}}, {0, 0, 60, 10}},
        {2, {{"position", "absolute"}}, {0, 0, 90, 10}, {"50px", "40px"}},
        {2, {{"width", "10px"}, {"height", "10px"}}, {0, 0, 10, 10}}});
  // in a column and where it is centered, no wider than its flex container
  lays({{0, {{"display", "block"}, {"position", "relative"}, {"width", "100px"}}, {0, 0, 100, 0}},
        {1, {{"display", "flex"}, {"flex-direction", "column"}}, {0, 0, 100, 0}},
        {2, {{"position", "absolute"}}, {0, 0, 100, 20}, {"50px", "50px", "50px"}},
        {1, {{"display", "flex"}, {"justify-content", "center"}}, {0, 0, 100, 0}},
        {2, {{"position", "absolute"}}, {0, 0, 100, 20}, {"50px", "50px", "50px"}}});
  // an item takes the room its row gains, also where that is less than its margin
  const auto row = lays({{0, {{"display", "flex"}, {"width", "100px"}}, {0, 0, 100, 20}},
                         {1, {{"margin-right", "10px"}}, {0, 0, 90, 20}, {"50px", "50px"}}});
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  cssStyle(row.front(), {{"display", "flex"}, {"width", "104px"}});
  stand(row, {{0, {}, {0, 0, 104, 20}}, {1, {}, {0, 0, 94, 20}}});
  // a least height that the content gives is that of the width the box has now
  const auto narrowed = lays({{0, {{"display", "flex"}, {"position", "relative"}, {"width", "200px"}}, {0, 0, 200, 0}},
                              {1, {{"position", "absolute"}, {"min-height", "min-content"}, {"width", "60px"}},
                               {0, 0, 60, 20}, {"50px", "50px"}}});
  check(peach_txn_begin(core, surface, &txn) == PEACH_OK);
  cssStyle(narrowed.back(), {{"position", "absolute"}, {"min-height", "min-content"}});
  stand(narrowed, {{0, {}, {0, 0, 200, 0}}, {1, {}, {0, 0, 100, 10}}});
  peach_core_destroy(core);
}

int main(int argc, char** argv) {
  if (argc == 2 && !std::strcmp(argv[1], "--scroll")) return peach_input_surface_replay();
  if (argc == 2 && !std::strcmp(argv[1], "--gestures")) return peach_input_gesture_replay();
  if (argc != 1) return 2;
  contract();
  controlStyles();
  std::printf("{\"native\":\"passed\"}\n");
}
#endif
