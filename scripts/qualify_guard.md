# Development checks for qualify.py

Use reviewed, credential-free source, JSON and private immutable scratch
directories. Run with Python 3.11+ and Git. Exit zero prints one JSON
receipt. Preserve stdout only on success with an exclusive-create writer.
No stage, mount, checkout or remote operation runs in the helper.

* Run `python3 scripts/qualify_guard.py fixture /absolute/root /absolute/inputs policy.json plan.json`
  before building a bwrap command. Each JSON file is an ordered list like
  `[{"source":"data","target":"/file","type":"file","mode":"ro"}]`.
  Keep the reviewed policy independent of the proposed plan. Use file or
  directory. Prepare all mountpoints first. Append only the returned argv
  array as the fixture bind arguments, without shell evaluation. Stop on
  failure. This checks a static fixture, with no protection against races
  or preexisting mounts. Use freshly created trees with no external links.
* Run `python3 scripts/qualify_guard.py metadata old.json new.json allowed.json`.
  Supply complete normalized metadata objects, e.g.
  `{"buildtool":"a","deps":["lib"],"options":[]}`. Preserve order and
  multiplicity. Only an exact transition like `{"buildtool":["a","b"]}`
  is supported. Use `{}` for identity. Extra fields must match.
* From a reviewed single commit directly above the full SHA-1 base, run
  `python3 scripts/qualify_guard.py pack /private/change.bundle BASE scripts/example.py`.
  List every changed file individually. Output uses exclusive creation.
  Transport the bundle separately from its trusted SHA-256 receipt.
  From a separate checkout at BASE run
  `python3 scripts/qualify_guard.py verify /private/change.bundle BASE SHA256 scripts/example.py`
  with independently approved paths. Verification checks the Git v2 bundle
  prerequisite, commit parent and changed regular files in a temporary bare
  repository. It never integrates changes. Review commit messages, authors
  and contents before packaging. This does not scan for secrets or authenticate
  an untrusted producer. Use complete local repositories without lazy fetching.

Run `python3 scripts/test_qualify_guard.py -v` for synthetic tests.

### Runner fixtures

The runner calls `fixture_args(work, policy, plan)` with an absolute fresh
attempt directory, staged inputs and two ordered lists. The helper creates
`work/fixtures` exclusively. It prepares empty typed targets there, binds
the tree read-only at `/work/fixtures`, then binds reviewed sources read-only
beneath it. A target of `/file` appears as `/work/fixtures/file` inside
this sandbox. The standalone fixture CLI instead validates an already
prepared filesystem root and emits root-relative destinations.

Use ordinary, single-link files and directories. Symlinks, hard-linked
files, special entries, noncanonical names and overlapping targets fail
preflight. Do not reuse a failed attempt or retry without isolation.
