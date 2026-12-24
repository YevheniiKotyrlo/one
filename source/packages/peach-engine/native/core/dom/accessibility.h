#pragma once

#include "host.h"
#include "../peach_core_accessibility.h"
#include <functional>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace peach_core_impl {

struct InteractionTag {
  std::string id;
  bool ignore = false;
};
// data-one-id and data-one-ignore by slot
using InteractionTags = std::unordered_map<int32_t, InteractionTag>;

// the elements of a tree that name its others. ids and labels are read apart, each once asked for
struct AccessibilityIndex {
  // the tree a part was read from
  struct Reading {
    int root = -1;
    uint64_t topology = 0, records = 0;
    bool operator==(const Reading&) const = default;
  };
  struct Label {
    peach_node node;
    // its place among the tree's labels
    uint32_t order;
  };
  struct Hash {
    using is_transparent = void;
    size_t operator()(std::string_view id) const { return std::hash<std::string_view>{}(id); }
  };
  struct Target {
    // the first element with the id
    peach_node node = PEACH_NODE_NONE;
    // whether a relation asked for it in this tree
    bool asked = false;
  };
  using IDs = std::unordered_map<std::string, Target, Hash, std::equal_to<>>;
  struct Labels {
    // in the tree's order. the ids point into the labels' records
    std::unordered_map<std::string_view, std::vector<Label>> byID;
    // the place of each label for no id, which names the control it holds
    std::unordered_map<peach_node, uint32_t> enclosing;
  };
  Reading idsRead, labelsRead;
  // the ids asked for, or with hasEveryID all of the tree
  IDs ids;
  bool hasEveryID = false;
  Labels labels;
};

// a scene-table host adds each node's accessibility record and paragraph text
// to the tree facts
class AccessibilityHost : public DomTree {
 public:
  virtual peach_core* core() const = 0;
  // the node's peach_txn_set_accessibility record, empty when it has none
  virtual const std::vector<uint8_t>& accessibility(int slot) const = 0;
  // a text node's laid out paragraph, false when it keeps none
  virtual bool paragraph(int slot, std::string_view& text) const = 0;
  // queues the accessibility action event for the node
  virtual void performed(peach_node node, uint32_t action) = 0;
  // kept between reads. the revisions change with the tree and with any node's record
  virtual AccessibilityIndex& index() const = 0;
  virtual uint64_t topologyRevision() const = 0;
  virtual uint64_t accessibilityRevision() const = 0;
};

// each takes a live slot (peach_core_accessibility.h)
size_t accessibilityRecordBytes(const AccessibilityHost&, int slot, uint8_t* out, size_t cap);
peach_status accessibilityRead(const AccessibilityHost&, int slot, peach_accessibility_record* out);
peach_status accessibilityActionRead(const AccessibilityHost&, int slot, uint32_t action,
                                     peach_accessibility_action* out);
size_t accessibilityLabel(const AccessibilityHost&, int slot, char* out, size_t cap);
size_t accessibilityDescription(const AccessibilityHost&, int slot, char* out, size_t cap);
size_t accessibilityText(const AccessibilityHost&, int slot, char* out, size_t cap);
void accessibilityLiveContent(const AccessibilityHost&, int slot, peach_accessibility_text_visitor visit,
                              void* user);
size_t accessibilityLiveText(const AccessibilityHost&, int slot, char* out, size_t cap);
size_t accessibilityRelation(const AccessibilityHost&, int slot, uint32_t relation, peach_node* out,
                             size_t cap);
size_t accessibilityOrder(const AccessibilityHost&, int slot, peach_node* out, size_t cap);
peach_status accessibilityPerform(AccessibilityHost&, int slot, uint32_t action);

void interactionApply(InteractionTags&, int slot, uint32_t flags, const uint8_t* bytes, size_t length);
peach_status interactionValidate(uint32_t flags, const void* id, size_t length);
peach_interaction_source interactionTarget(const AccessibilityHost&, const InteractionTags&, int slot, char* out,
                                           size_t cap, size_t* length);

}  // namespace peach_core_impl
