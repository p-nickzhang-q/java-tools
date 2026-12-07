# Repeatable compatibility verification

## Run locally

Requires Git, tar, Python 3.8+, a JDK 17 with `javap`, and Maven. Select a trusted
baseline commit or tag explicitly; the initial refactoring baseline is
`431b0e68a01b790a77a9e6bb862cc8e8ef7ee51b`.

```bash
python3 -m unittest discover -s scripts -p 'test_*.py' -v
python3 scripts/verify.py --baseline 431b0e6
```

On this workstation, after dependencies have been downloaded:

```bash
export MAVEN="$HOME/.local/share/JetBrains/Toolbox/apps/intellij-idea/plugins/maven/lib/maven3/bin/mvn"
PYTHONDONTWRITEBYTECODE=1 python3 scripts/verify.py --baseline 431b0e6 --offline
```

`--maven /path/to/mvn` overrides `MAVEN`. Maven still uses its normal settings and
local dependency cache; the script never changes global settings.

## What the gate does

1. Resolves the baseline ref to a commit and exports its build inputs into a
   temporary directory. Builds its production sources with `clean compile`.
2. Copies the current working tree's tracked and non-ignored source/POM inputs
   into a second temporary directory. Includes uncommitted changes and new tests;
   excludes existing targets, Maven artifacts and unrelated files. Compiles all
   modules and all test sources with `-DskipTests clean test-compile`, including
   the original MySQL integration test sources, without executing those tests.
3. Compares `javap -protected -s` output for every class in all nine library modules
   (`common`, `excel`, `jpa`, `word`, `pdf`, `all`, `mybatis-plus`, `map-to-sql`,
   `services`). Requires strict equality and writes both snapshots plus a diff.
4. Requires all production class files in those modules to use Java 8 major 52.
5. Runs the selected library tests described in `docs/testing.md`. Requires the
   expected Java suites and both Kotlin discovery suites to execute without
   skipped or failed test cases. Copies fresh Surefire XML reports.

Only the current tree's `target/verification/` receives reports. Compilation uses
temporary source snapshots, which are removed on exit; existing module targets
are not cleaned. Maven dependencies may be downloaded into its normal cache.
There are no `install` or `deploy` goals, no writes to `maven-repo/`, and no MySQL
connections from the selected tests.

Reports include baseline commit, build logs, per-module API snapshots,
`api.diff`, test logs and Surefire XML. Start with the log named in a failure.
Old test reports and logs are removed before each run so failures do not display
stale successes. Run one verification process at a time in a given checkout.

## Scope and limitations

This is a conservative signature guard, not a full compatibility proof. It catches
removed/changed signatures and rejects additions too, including generated class
changes. An intentional API addition needs an explicit baseline/review decision;
do not silently suppress the diff. A baseline commit may be a source snapshot,
not necessarily a released artifact. Use the actual release commit when known.

The guard does not compare Kotlin metadata, inline function bodies, annotation
semantics, serialization, constant values or exception behavior. It does not
prove Java 8 standard-library availability when compiling on JDK 17, nor execute
on a Java 8 runtime. Behavioral tests and downstream upgrade testing remain
necessary. JVM bytecode target and Java runtime compatibility are distinct.

Baseline POMs are executable build inputs. Only run against trusted refs in a
sandbox suitable for running project build plugins. The workflow uses read-only
repository permissions and no deployment credentials.

## Mixed-language test discovery

The parent POM explicitly compiles both `src/test/java` (the historical mixed
source directory) and `src/test/kotlin` during `process-test-sources`.
`FilterMapMixedSourceTest` and `FilterMapKotlinTest` are real DSL behavior tests
placed in those two directories. The script requires both suite reports, rather
than trusting a successful build that might have skipped Kotlin tests.

## CI

`.github/workflows/verify.yml` runs this gate on master pushes, pull requests and
manual dispatch. Manual dispatch accepts an explicit trusted baseline; automatic
runs use the pinned initial refactoring baseline. Reports upload even on failure.
The workflow has been exercised locally through the same Python/Maven command;
GitHub-hosted execution still needs confirmation after push.

The existing `ci` Maven profile is not used: Maven combines its module list with
the root list, so `-Pci` still includes the integration-test modules. This was
confirmed with `mvn -Pci validate`. Its behavior remains unchanged; explicit
`-pl` selection is the safe library-test route.
