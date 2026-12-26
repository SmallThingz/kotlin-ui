# Qualification examples

Each pair supplies stage commands, tracked files and outputs for the runner.
Add the reviewed source and resource settings described in [the workflow](../qualify.md).
Use a fresh target for each pair. Release consumes the focused stage's target.
Only the files named in each stage's outputs qualify for reuse.

To minimize compiler work and SSD writes, use `"full": false` for changes
since a qualified baseline. Keep the same private store for identical
native runs and read the original artifacts through the reuse receipt.
Use `--preview` to check routing before an expensive run. Preview can still
stage files. Keep both stages on one release profile and avoid clean builds.

* **hello.json** builds one Python zip application and checks its greeting.
  Release checks and copies that same archive. Run the retained artifact
  with `python3 hello.pyz Ada` to print `Hello, Ada!`.
* **qt.json** requires CMake, C++17, Qt 6 Widgets and the offscreen plugin.
  The existing mail test executable checks the widget behavior before
  showcase links against the same release library.
  CMake also needs the MyVid subdirectory and theme test sources during
  configuration. Only the mail test and showcase targets are requested.
* **mywm.json** packages only the [desktop binding](../../docs/desktop.md).
  Add an `inputs` map to a local copy of this plan. Its key is
  `mywm/src/ui/shared.rs` and its value records the independently reviewed
  file's `size` and `sha256`. The mount request needs a matching entry
  in a separately reviewed policy. The fixture supplies bytes only.
  The focused command checks the exported Rust binding against the consumer.
  A pass says nothing about window manager behavior.
* **rust.json** illustrates a dependency-free external Cargo package with
  a locked binary named reader and nonempty library tests. Replace the
  tracked file list and binary name with your application's exact values.
  External dependencies need a separately reviewed offline vendor tree.
* **kotlin.json** selects the existing [host runner](../host/README.md).
  Warm its private cache separately. It runs focused JVM tests only.
