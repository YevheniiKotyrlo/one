#pragma once

#include "query_condition.h"
#include "value_substitution.h"

namespace peach::css {

std::optional<bool> evaluateValueQuery(ValueView, const QueryEnvironment&,
                                      const LookupVariable&, const FindVariableRegistration&,
                                      ValueDependencies&, const ComputeLength& = {});
bool stylePropertySet(const SharedValue&, const VariableRegistration*);
// a registered value computes on the element a style() asks about before the two are compared
bool stylePropertyIs(const SharedValue&, std::string_view expected, const VariableRegistration*,
                     const ComputeLength& = {}, const LookupVariable& = {});

}
