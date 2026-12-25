#include "../../source/packages/peach-engine/native/core/style/cascade/style_queries.h"
#include "../../source/packages/peach-engine/native/core/style/cascade/value_properties.h"
#include "../../source/packages/peach-engine/native/core/style/gradient_style.h"
#include "../../source/packages/peach-engine/native/core/style/peach_core_closure_fields.h"
#include "../../source/packages/peach-engine/native/text/text_record.h"

#include <unistd.h>

#include <cmath>
#include <csignal>
#include <cstdio>
#include <fstream>
#include <iterator>
#include <string>
#include <vector>

// no element of these pages has a blended background or a variable font
std::optional<SkBlendMode> peach_style_store::backgroundBlendMode(std::string_view) { return std::nullopt; }
std::optional<peach_style_store::BackgroundPositionComponent>
peach_style_store::parseBackgroundPositionComponent(std::string_view) { return std::nullopt; }
std::vector<peach_font_axis> peach_text::fontVariationAxes(std::string_view) { return {}; }

namespace {

using namespace peach::css;

int failures = 0;

void check(bool passed, const std::string& what) {
  if (passed) return;
  std::fprintf(stderr, "failed: %s\n", what.c_str());
  ++failures;
}

void same(double actual, double expected, const std::string& what) {
  check(std::abs(actual - expected) < 1e-6,
        what + ": " + std::to_string(actual) + ", not " + std::to_string(expected));
}

struct Page {
  StyleDocument document;
  StyleQueries queries{document};
  ValueResolver resolver;
  StyleInputs inputs;
  uint32_t slots = 0, fontAsks = 0;
  Node root;

  Page(const std::string& sheet, std::string_view tag, std::string_view classes) {
    measureFont(0.6);
    QueryEnvironment environment;
    environment.viewport = QuerySize{400, 800};
    queries.setEnvironment(environment);
    check(document.addSheet(1, 0, std::span(reinterpret_cast<const uint8_t*>(sheet.data()), sheet.size())),
          "the sheet loads");
    document.flushSheets();
    check(queries.synchronizeSheets(document.activeChunks()), "its @property rules are read");
    root = add(classes, tag);
  }

  void measureFont(double digit) {
    const auto measured = [this](double share) {
      return [this, share](std::string_view, double size, double, bool) { return ++fontAsks, std::optional(size * share); };
    };
    inputs.zeroAdvance = measured(digit);
    inputs.xHeight = measured(0.45);
    inputs.normalLineHeight = measured(1.25);
  }
  Node add(std::string_view classes, std::string_view tag = "div") {
    const Node node{slots++, 1};
    document.adopt(node, tag, true);
    document.identity(node, {}, classes);
    return node;
  }
  Node below(Node parent, std::string_view classes) {
    std::vector<Node> children;
    for (Slot slot = document.element(parent)->first; slot != noSlot; slot = document.elementAt(slot)->next)
      children.push_back(document.elementAt(slot)->node);
    const auto child = children.emplace_back(add(classes));
    document.children(parent, children, false);
    return child;
  }
  void show() { queries.restyle(resolver, {.root = root, .inputs = &inputs}); }
  const ComputedStyle& style(Node node) { return *document.element(node)->computed; }
  double width(Node node) {
    const auto* entry = style(node).entry(StyleGroup::Box, PEACH_FIELD_width);
    return entry ? entry->value[0] : NAN;
  }
  std::vector<double> pixels(Node node, std::string_view name) {
    std::vector<double> lengths;
    for (const auto& token : *queries.customValue(node, name))
      if (token.kind == ValueTokenKind::Dimension && token.text == "px") lengths.push_back(token.number);
    return lengths;
  }
};

void lengthsAreInheritedInPixels(const std::string& sheet) {
  const struct { const char* parent; const char* child; double width; const char* what; } cases[]{
    {"large em", "small gap", 40, "a length in em"},
    {"large", "small em gap", 20, "a length in em on the element that reads it"},
    {"large sum", "small gap", 22, "a length in a calc()"},
    {"large glyphs", "small gap", 24, "a length in ch"},
    {"large tall lines", "small low gap", 60, "a length in lh"},
    {"large lines", "small gap", 50, "a length in lh where the line height is normal"},
    {"sized", "small gap", 40, "a length in em of a font sized by a variable"},
    {"large em handed", "small plain", 40, "a variable that takes a length in em"},
    {"large kept", "small plain", 60, "a variable that takes one no child inherits"},
    {"large spaced", "small low plain", 40, "a length in lh of a line height that reads one in em"},
    {"large em", "small declared", 7, "a style() that asks for em"},
    {"large em", "small measured", 8, "a style() that asks for pixels"},
    {"large pixels", "small ch", 9, "a style() that asks for ch"},
    {"large glyphs", "small ch", 9, "a style() that asks for ch of a length in ch"},
    {"large exes", "small ex", 9, "a style() that asks for ex"},
    {"large tall lines", "small low lh", 9, "a style() that asks for lh"},
    {"large lines", "small lh", 9, "a style() that asks for lh where the line height is normal"},
    {"large root", "small rem", 9, "a style() that asks for rem"},
    {"large rootlines", "small rlh", 9, "a style() that asks for rlh"},
    {"large view", "small vw", 9, "a style() that asks for vw"},
  };
  Page page(sheet, "div", "");
  std::vector<Node> children;
  for (const auto& each : cases) children.push_back(page.below(page.below(page.root, each.parent), each.child));
  page.show();
  for (size_t at = 0; at < children.size(); ++at) same(page.width(children[at]), cases[at].width, cases[at].what);

  const auto sizes = page.below(page.root, "large em"), reader = page.below(sizes, "small gap");
  page.show();
  page.document.identity(sizes, {}, "small em");
  page.show();
  same(page.width(reader), 20, "a length in em once the font it is measured by changes");
  check(serializeValue(*page.queries.customValue(reader, "--gap")) == "20px", "a length is read back in pixels");
}

void askedAgain(const std::string& sheet) {
  Page page(sheet, "div", "");
  const auto card = page.below(page.root, "large card forty");
  const auto named = page.below(page.below(card, "small"), "card-em");
  const auto glyphs = page.below(page.below(page.root, "large pixels"), "small ch");
  const auto frame = page.below(page.root, "frame");
  const auto half = page.below(page.below(frame, "half"), "cqw");
  const auto hundred = page.below(page.below(frame, "hundred"), "cqw");
  const auto field = page.below(page.below(page.root, "large pixels"), "large field");
  page.show();
  const auto selection = page.queries.computePseudo(
      field, GeneratedPseudo::Selection, {.tag = "#selection"}, page.resolver, page.inputs);
  check(selection && selection->entry(StyleGroup::Paint, PEACH_FIELD_backgroundColor),
        "a style() that asks for ch around the ::selection of a field");
  same(page.width(named), 9, "a style() that asks a named container for em");
  page.document.identity(card, {}, "card forty");
  page.show();
  check(std::isnan(page.width(named)), "a style() that asks for em once the font of its container changes");
  page.measureFont(0.5);
  page.document.fontMetricsChanged();
  page.show();
  check(std::isnan(page.width(glyphs)), "a style() that asks for ch once the font has other digits");
  page.queries.contentBox(frame, QuerySize{200, 100});
  page.show();
  same(page.width(half), 9, "a style() that asks for cqw of a length in cqw");
  same(page.width(hundred), 9, "a style() that asks for cqw once the container around it has a size");
  page.queries.contentBox(frame, QuerySize{300, 100});
  page.show();
  same(page.width(half), 9, "a style() that asks for cqw of a length that changes with it");
  check(std::isnan(page.width(hundred)), "a style() that asks for cqw once the container around it changes");
}

void linesMeasureLengths(const std::string& sheet) {
  Page page(sheet, "div", "");
  const auto large = page.below(page.root, "large"), scaled = page.below(page.root, "large scaled");
  const struct { Node parent; const char* child; double width; const char* what; } cases[]{
    {page.root, "large line", 25, "a line of a normal height"},
    {large, "small doubled", 50, "a line of twice the parent's normal height"},
    {scaled, "small doubled", 60, "a line of twice the parent's height, a number"},
    {large, "lined", 25, "a font size of the parent's normal line"},
    {page.root, "large lettered", 30, "a line of the height the element ends with"},
  };
  std::vector<Node> children;
  for (const auto& each : cases) children.push_back(page.below(each.parent, each.child));
  page.show();
  for (size_t at = 0; at < children.size(); ++at) same(page.width(children[at]), cases[at].width, cases[at].what);
  const auto* letters = page.style(children.back()).entry(StyleGroup::Inherited, PEACH_FIELD_letterSpacing);
  same(letters ? letters->value[0] : NAN, 30, "letters a line apart, whichever comes first");
  check(!page.style(children.front()).text().lineHeight, "a normal line height stays normal");
}

void otherLengthsToo(const std::string& sheet) {
  Page page(sheet, "div", "");
  const auto share = page.below(page.below(page.root, "large share"), "small");
  const auto list = page.below(page.below(page.root, "large list"), "small");
  const auto outer = page.below(page.root, "frame"), half = page.below(outer, "half");
  const auto inner = page.below(half, "frame"), reader = page.below(inner, "gap");
  page.show();
  check(page.pixels(share, "--inset") == std::vector<double>{20}, "a length beside a percentage is in pixels");
  check(page.pixels(list, "--gaps") == std::vector<double>{20, 40}, "each length of a list is in pixels");
  page.queries.contentBox(outer, QuerySize{200, 100});
  page.queries.contentBox(inner, QuerySize{40, 100});
  page.show();
  same(page.width(reader), 100, "a length in cqw is of the container it was set in");

  Page html(sheet, "html", "large root");
  const auto below = html.below(html.root, "small gap");
  html.show();
  same(html.width(below), 40, "a length in rem on the root");
}

void samplesMeasureAlike(const std::string& sheet) {
  Page page(sheet, "div", "");
  page.below(page.root, "large pulse");
  page.show();
  check(page.fontAsks == 0, "a background that names no unit of the font asks the font for nothing");

  const auto frame = page.below(page.root, "frame"), sweep = page.below(frame, "large sweep");
  const auto sampled = [&](Node node, double number, const char* unit) {
    const auto& background = page.style(node).animatedBackground;
    if (!background) return double(NAN);
    const ValueToken token{ValueTokenKind::Dimension, unit, number, std::to_string(number) + unit};
    uint32_t reads = 0;
    return pointValue(ValueView(&token, 1), background->lengths, reads).value_or(NAN);
  };
  page.show();
  check(page.fontAsks == 3, "a background asks the font once for each unit it names");
  same(sampled(sweep, 2, "em"), 40, "a sample of an animated background measures em");
  same(sampled(sweep, 2, "ch"), 24, "a sample of an animated background measures ch");
  same(sampled(sweep, 2, "ex"), 18, "a sample of an animated background measures ex");
  same(sampled(sweep, 2, "lh"), 50, "a sample of an animated background measures lh");
  page.queries.contentBox(frame, QuerySize{200, 100});
  page.show();
  same(sampled(sweep, 50, "cqw"), 100, "a sample of an animated background measures cqw");
  const auto digits = page.below(page.root, "large digits");
  page.show();
  same(sampled(digits, 2, "ch"), 24, "a sample of an animated background that names ch alone");
  page.measureFont(0.5);
  page.document.fontMetricsChanged();
  page.show();
  same(sampled(digits, 2, "ch"), 20, "a sample of an animated background measures ch once the font has other digits");
}

void loopsAreInvalid(const std::string& sheet) {
  Page page(sheet, "div", "");
  const auto loop = page.below(page.root, "loop"), chase = page.below(page.root, "chase");
  const auto reader = page.below(chase, "gap");
  page.show();
  same(page.style(loop).text().fontSize, 16, "a font size that reads a length in its own em is inherited");
  same(page.width(loop), 5, "a length in em of the font size that reads it is the registered first value");
  same(page.style(chase).text().fontSize, 16, "a font size is inherited when another length asks for it first");
  same(page.width(reader), 48, "a length outside the loop is in em of the inherited size");

  Page html(sheet, "html", "rooted");
  // each new size of the root styles the page again, so a loop nobody finds has no end
  std::signal(SIGALRM, [](int) {
    constexpr char said[] = "failed: a page whose root font size reads a length in rem is never styled\n";
    if (write(STDERR_FILENO, said, sizeof said - 1)) _exit(1);
  });
  alarm(10);
  html.show();
  alarm(0);
  same(html.style(html.root).text().fontSize, 16, "a root font size that reads a length in rem is the first one");
}

}  // namespace

int main(int, char** arguments) {
  std::ifstream file(std::string(arguments[1]) + "/lengths.sheet", std::ios::binary);
  const std::string sheet{std::istreambuf_iterator<char>(file), {}};
  lengthsAreInheritedInPixels(sheet);
  askedAgain(sheet);
  linesMeasureLengths(sheet);
  otherLengthsToo(sheet);
  samplesMeasureAlike(sheet);
  loopsAreInvalid(sheet);
  if (failures) return 1;
  std::puts("registered lengths: each is in pixels where it is set, and inherited so");
}
