#include "../../source/packages/peach-engine/native/core/accessibility/accessibility_record.h"
#include "../../source/packages/peach-engine/native/core/dom/accessibility.h"
#include "../../source/packages/peach-engine/native/core/peach_core_list.h"

#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <sstream>
#include <string>
#include <vector>

// no element of these pages is a list's row
extern "C" peach_status peach_list_row_read(peach_core*, peach_node, peach_list_row_record*) {
  return PEACH_E_INVALID;
}

namespace {

using namespace peach_core_impl;
namespace wire = peach::accessibility::wire;

struct Element {
  uint32_t html = 0;
  std::string id, labelFor, labelledBy, describedBy;
};

std::vector<std::string> split(const std::string& ids) {
  std::istringstream list(ids);
  std::vector<std::string> out;
  for (std::string id; list >> id;) out.push_back(id);
  return out;
}

// as web/accessibility-record.ts writes it: 12 words, the 34 of an html element, two for each id, then the text
std::vector<uint8_t> record(const Element& element) {
  constexpr size_t extension = 12, ids = extension + wire::kSemanticBytes / 4;
  const auto labelledBy = split(element.labelledBy), describedBy = split(element.describedBy);
  std::vector<uint32_t> words(ids + 2 * (labelledBy.size() + describedBy.size()));
  std::string text;
  const auto put = [&](size_t at, const std::string& value) {
    words[at] = uint32_t(words.size() * 4 + text.size());
    words[at + 1] = uint32_t(value.size());
    text += value;
  };
  words[0] = wire::kExtended | wire::kSemantic;
  for (size_t at : {4, 6, 8, 10, 12, 14}) put(at, "");
  put(extension + 4, element.id);
  words[extension + wire::kRelationCounts[PEACH_ACCESSIBILITY_LABELLED_BY]] = uint32_t(labelledBy.size());
  words[extension + wire::kRelationCounts[PEACH_ACCESSIBILITY_DESCRIBED_BY]] = uint32_t(describedBy.size());
  words[extension + 19] = element.html << wire::kHtmlLabelShift | (element.labelFor.empty() ? 0 : wire::kHasLabelFor);
  put(extension + 20, "");
  put(extension + 28, element.labelFor);
  size_t at = ids;
  for (const auto* list : {&labelledBy, &describedBy})
    for (const auto& id : *list) {
      put(at, id);
      at += 2;
    }
  std::vector<uint8_t> bytes(words.size() * 4);
  std::memcpy(bytes.data(), words.data(), bytes.size());
  bytes.insert(bytes.end(), text.begin(), text.end());
  if (wire::validate(bytes.data(), bytes.size()) != PEACH_OK) {
    std::fprintf(stderr, "the check wrote no accessibility record\n");
    std::exit(1);
  }
  return bytes;
}

class Page final : public AccessibilityHost {
 public:
  mutable size_t reads = 0;

  Page() { add(-1, {}); }

  int add(int parent, const Element& element, int before = -1) {
    const int slot = int(nodes_.size());
    nodes_.push_back({parent, -1, -1, record(element), ""});
    if (parent >= 0) {
      int* link = &nodes_[parent].firstChild;
      while (*link != before) link = &nodes_[*link].nextSibling;
      nodes_[slot].nextSibling = before;
      *link = slot;
    }
    ++topology_;
    return slot;
  }
  int text(int parent, const std::string& value) {
    const int slot = add(parent, {});
    nodes_[slot].record.clear();
    nodes_[slot].text = value;
    return slot;
  }
  void change(int slot, const Element& element) {
    nodes_[slot].record = record(element);
    ++records_;
  }
  void rewrite(int slot, const std::string& value) { nodes_[slot].text = value; }
  size_t size() const { return nodes_.size(); }

  std::string label(int slot) const { return read(accessibilityLabel, slot); }
  std::string description(int slot) const { return read(accessibilityDescription, slot); }

  peach_core* core() const override { return nullptr; }
  const std::vector<uint8_t>& accessibility(int slot) const override {
    ++reads;
    return nodes_[slot].record;
  }
  bool paragraph(int, std::string_view&) const override { return false; }
  void performed(peach_node, uint32_t) override {}
  AccessibilityIndex& index() const override { return index_; }
  uint64_t topologyRevision() const override { return topology_; }
  uint64_t accessibilityRevision() const override { return records_; }

  const peach_device& device() const override { return device_; }
  int container() const override { return 0; }
  int root() const override { return 0; }
  int resolve(peach_node node) const override { return int(node) - 1; }
  bool live(int) const override { return true; }
  peach_node handle(int slot) const override { return peach_node(slot + 1); }
  peach_node_kind kind(int slot) const override {
    return nodes_[slot].text.empty() ? PEACH_NODE_BOX : PEACH_NODE_TEXT;
  }
  bool generated(int) const override { return false; }
  const int32_t* integers(int) const override { return nullptr; }
  const double* doubles(int) const override { return nullptr; }
  int parent(int slot) const override { return nodes_[slot].parent; }
  int firstChild(int slot) const override { return nodes_[slot].firstChild; }
  int nextSibling(int slot) const override { return nodes_[slot].nextSibling; }
  std::string_view text(int slot) const override { return nodes_[slot].text; }
  const peach_core_style::Authored& authoredLayout(int) const override {
    return peach_core_style::kDefaultLayout;
  }
  bool isScrollContainer(int) const override { return false; }
  bool inTransaction() const override { return false; }
  void requestFrame() override {}
  void settleLayout() override {}

 private:
  struct Node {
    int parent, firstChild, nextSibling;
    std::vector<uint8_t> record;
    std::string text;
  };
  template <class Property>
  std::string read(Property property, int slot) const {
    std::string value(property(*this, slot, nullptr, 0), '\0');
    property(*this, slot, value.data(), value.size());
    return value;
  }
  std::vector<Node> nodes_;
  mutable AccessibilityIndex index_;
  peach_device device_{};
  uint64_t topology_ = 0, records_ = 0;
};

constexpr uint32_t kLabel = PEACH_ACCESSIBILITY_HTML_LABEL, kField = PEACH_ACCESSIBILITY_HTML_LABELABLE;

void expect(const char* what, const std::string& actual, const std::string& expected) {
  if (actual == expected) return;
  std::fprintf(stderr, "%s: \"%s\", expected \"%s\"\n", what, actual.c_str(), expected.c_str());
  std::exit(1);
}

int labelled(Page& page, int parent, const std::string& text, const std::string& id = "", int before = -1) {
  const int label = page.add(parent, {.html = kLabel, .labelFor = id}, before);
  page.text(label, text);
  return label;
}

void names() {
  Page page;
  const int first = labelled(page, 0, "First", "field");
  const int around = labelled(page, 0, "Around");
  const int field = page.add(around, {.html = kField, .id = "field"});
  labelled(page, 0, "Last", "field");
  const int alone = page.add(0, {.html = kField, .id = "alone"});
  expect("a field with a label around it and two for its id", page.label(field), "First Around Last");
  expect("a field no label names", page.label(alone), "");

  page.change(first, {.html = kLabel, .labelFor = "alone"});
  expect("the field a label left", page.label(field), "Around Last");
  expect("the field a label came to name", page.label(alone), "First");
  page.rewrite(page.firstChild(first), "Second");
  expect("a field whose label reads another text", page.label(alone), "Second");
  labelled(page, 0, "New", "field", around);
  expect("a field with a label put before the one around it", page.label(field), "New Around Last");
}

void relations() {
  Page page;
  const int field =
      page.add(0, {.html = kField, .id = "field", .labelledBy = "b a a missing", .describedBy = "hint"});
  page.text(page.add(0, {.id = "a"}), "A");
  page.text(page.add(0, {.id = "a"}), "the second a");
  page.text(page.add(0, {.id = "b"}), "B");
  const int hint = page.add(0, {.id = "hint"});
  page.text(hint, "Hint");
  expect("a field two elements label", page.label(field), "B A");
  expect("a field an element describes", page.description(field), "Hint");
  page.change(hint, {.id = "other"});
  expect("a field whose description left", page.description(field), "");
}

void cost() {
  constexpr int kFields = 200, kOthers = 10;
  Page page;
  std::vector<int> fields;
  for (int index = 0; index < kFields; ++index) {
    const auto id = "field" + std::to_string(index);
    const int row = page.add(0, {});
    labelled(page, row, id, id);
    fields.push_back(page.add(row, {.html = kField, .id = id, .describedBy = id + "-hint"}));
    page.text(page.add(row, {.id = id + "-hint"}), id + " hint");
    for (int other = 0; other < kOthers; ++other) page.add(row, {});
  }
  page.reads = 0;
  for (size_t index = 0; index < fields.size(); ++index) {
    const auto id = "field" + std::to_string(index);
    expect("a field of the form", page.label(fields[index]), id);
    expect("the hint of a field of the form", page.description(fields[index]), id + " hint");
  }
  if (page.reads <= 10 * page.size()) return;
  std::fprintf(stderr, "the names and hints of %d fields read %zu records of a page of %zu elements, expected at most %zu\n",
      kFields, page.reads, page.size(), 10 * page.size());
  std::exit(1);
}

}  // namespace

int main() {
  names();
  relations();
  cost();
  std::puts("Control names check passed.");
}
