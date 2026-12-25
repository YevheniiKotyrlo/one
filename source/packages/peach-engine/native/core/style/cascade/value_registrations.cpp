#include "value_registrations.h"

#include "value_properties.h"

#include <algorithm>
#include <cstdio>

namespace peach::css {
namespace {

bool validType(const RegistrationAlternative& grammar, ValueView value) {
  value = trimValue(value);
  if (grammar.type == RegistrationType::Literal)
    return value.size() == 1 && value.front().kind == ValueTokenKind::Ident &&
           value.front().text == grammar.literal;
  constexpr std::string_view types[]{
    "", "length", "number", "percentage", "length-percentage", "color", "image",
    "url", "integer", "angle", "time", "resolution", "transform-function",
    "transform-list", "custom-ident",
  };
  return matchesRegisteredType(types[static_cast<size_t>(grammar.type)], value);
}

bool validAlternative(const RegistrationAlternative& grammar, ValueView value) {
  if (grammar.repeat == RegistrationRepeat::Once) return validType(grammar, value);
  if (grammar.repeat == RegistrationRepeat::Space) {
    const auto terms = valueTerms(value);
    return !terms.empty() && std::all_of(terms.begin(), terms.end(),
      [&](ValueView term) { return validType(grammar, term); });
  }
  for (;;) {
    const auto comma = valueSeparator(value, ValueTokenKind::Comma);
    if (!validType(grammar, value.first(comma))) return false;
    if (comma == value.size()) return true;
    value = value.subspan(comma + 1);
  }
}

// lengths compute to pixels, and a bare 0 to one with a unit, so each is a length in the calc() it is put into
SharedValue inPixels(SharedValue value, const ComputeLength& length, const LookupVariable& lookup) {
  std::shared_ptr<ValueTokens> computed;
  size_t depth = 0;
  for (size_t at = 0; at < value->size(); ++at) {
    const auto& token = (*value)[at];
    if (token.kind == ValueTokenKind::Function || token.kind == ValueTokenKind::OpenParen) ++depth;
    else if (token.kind == ValueTokenKind::CloseParen) --depth;
    std::optional<double> pixels;
    if (token.kind == ValueTokenKind::Number && !depth) pixels = 0;
    else if (length && token.kind == ValueTokenKind::Dimension && token.text != "px" &&
             matchesRegisteredType("length", ValueView(&token, 1))) {
      pixels = length(token, lookup);
      if (!pixels) return {};
    }
    if (!pixels) continue;
    if (!computed) computed = std::make_shared<ValueTokens>(*value);
    char spelling[32];
    std::snprintf(spelling, sizeof spelling, "%.6gpx", *pixels);
    (*computed)[at] = {ValueTokenKind::Dimension, "px", *pixels, spelling};
  }
  return computed ? computed : value;
}

}  // namespace

VariableRegistration valueRegistration(const PropertyRegistration& registration, SharedValue initial) {
  VariableRegistration value{registration.inherits, std::move(initial), {}};
  if (registration.alternatives.size() == 1 && registration.alternatives[0].repeat == RegistrationRepeat::Once)
    value.singleType = registration.alternatives[0].type;
  if (!registration.alternatives.empty()) {
    value.compute = [syntax = registration.alternatives](SharedValue declared, const ComputeLength& length,
                                                         const LookupVariable& lookup) -> SharedValue {
      const auto taken = std::find_if(syntax.begin(), syntax.end(),
        [&](const RegistrationAlternative& alternative) { return validAlternative(alternative, *declared); });
      if (taken == syntax.end()) return {};
      const bool holdsLengths =
          taken->type == RegistrationType::Length || taken->type == RegistrationType::LengthPercentage;
      return holdsLengths ? inPixels(std::move(declared), length, lookup) : declared;
    };
    if (value.initial) value.initial = value.compute(std::move(value.initial), {}, {});
  }
  return value;
}

}  // namespace peach::css
