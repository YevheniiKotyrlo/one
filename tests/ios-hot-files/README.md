# iOS hot files check

Run `tests/ios-hot-files/run.sh` with Bun installed.

A release for iOS compiles its hot files for speed and the rest for size. A host file whose code depends on what an app links ships as one object for each set of services. The check makes the names of those objects from the files as they stand and reads each back to its file, which is the name the list of hot files holds.
