# Control names check

Run `tests/control-names/run.sh` with a C++20 compiler (`c++`, or the one `CXX` names).

A control takes its name from the labels that name it, wherever they stand in the page. The check gives the core's name computation a page of real accessibility records and counts the records it reads:

- a control is named by the label for its id, by the label around it, or by several of them in the page's order, and by the elements `aria-labelledby` and `aria-describedby` list, the first with an id winning;
- a name follows a label whose text, id or place changes;
- the names and descriptions of a page's 200 fields, each read for its length and then for its bytes as the hosts do, read the page a few times, not once for each field.

It cannot measure what a commit costs. Change one text on a page with many labelled fields for that.
