# Offline fixture selector

This is a manual cross-repository, fixture-file selection planner. The existing
`scripts/affected.py` and `scripts/qualify.py` workflow remains authoritative for
checking an isolated clean pinned Git delta, choosing approved qualification
stages, executing guarded work and verifying receipts. This tool is not
imported by or a replacement for that workflow; it has no checkout, cache,
build, execution or acceptance authority.

Use Python 3.9+ on Linux. From `scripts/fixture-selector/` run

    python3 -B select_cases.py examples/public.json --list
    python3 -B select_cases.py examples/public.json --case myted:launcher-alias
    python3 -B select_cases.py examples/public.json --touched myfm:tests/ui_sidebar_resize.py
    python3 -B select_cases.py examples/public.json --touched myted:src/history_codec.rs --touched myfm:build/myfm
    python3 -B -m unittest -v test_select_cases

The first four commands only print JSON. The last tests the planner.
No repository checkout, network, third-party packages or application binary
is needed. Selectors are data. Do not evaluate them as shell commands.

## Contract

Use the example as a template. Version 1 maps unique repository aliases to
lowercase 40- or 64-digit revision hashes. These are provenance labels.
The helper never checks the current checkout. Each repo:case key names a
case. Its selector is an exact repo:fixture-file path. Selection is at
file granularity. It does not parse test functions or ignored benchmarks.

Declare a boundary containing the selector itself and every path affecting
that case, including shared dependencies under other repository aliases.
A trailing slash in a boundary means all descendants of a directory.
Otherwise matching is exact and case-sensitive. Always list shared paths
in every affected case. Incomplete declarations can omit affected cases.
No transitive dependencies are inferred.

Repeat --case for an intentional subset, or --touched for every changed
file including both sides of renames. The modes are exclusive. Unknown
exact IDs and invalid input fail with exit 2. A valid but unmapped touched
path anywhere selects all declared cases across all repositories and
appears in review_unmapped. Treat that as a request for manual review.
An empty matched list on a fallback row means it was included conservatively.
For a complete app review include tests outside this sample inventory too.

Input is a regular UTF-8 JSON file up to 256 KiB, with no duplicate keys.
Use up to 64 repositories, 512 cases and 256 distinct entries per boundary
or selection. Names use ASCII letters, digits, dots, underscores and hyphens
with an alphanumeric first character. Paths additionally allow plus signs,
directory separators and leading dots in components. Absolute paths,
traversal, whitespace, shell syntax and glob patterns are rejected.

## Public examples

The sample covers four fixtures from ItsMeSamey/myfm and ItsMeSamey/myted.
See public-source.json in this directory for commit-pinned source
links, tree IDs, blob IDs and SHA-256 values. Source files were read as data
and checked against the public Git tree. The helper itself is offline.
MyFM's sidebar scripts reference build/myfm, with an optional alternate
binary for resize. The example assumes the default and groups both under
broad UI and core source directories. MyTed's allocation fixture includes
src/history_codec.rs directly. Its launcher fixture inspects a staged
desktop entry and icon alias. Packaging boundaries reflect those inputs.
An alternate binary, changed toolchain, staged package or external data
requires separate review. The sample does not cover every application test.

Exit 0 means the plan was produced. It makes no claim about freshness,
build requirements, previous execution, success or authorization to run.
