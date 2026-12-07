# Compatibility-first refactoring

## Goal and constraints

Improve maintainability without requiring changes in unknown downstream projects.
Keep all modules, Maven coordinates, published classes, public signatures, enum
constants and transitive dependencies. Preserve filter values, callback routing,
null/blank handling and exceptions. Do not deploy or edit `maven-repo/`.

A change to surprising existing behavior is a separate bug fix, not an incidental
part of this refactoring. Introduce opt-in behavior or a migration plan where a
fix could affect consumers.

## Ordered batches

### 1. Common filter dispatch (complete)

- Establish the unmodified build and test baseline.
- Test the existing public boundaries: `Operator.getByOperator`, both
  `Operator.getParseInstanceAndParse` overloads, and public parser `parse` methods,
  observing the `ParseStrategy` adapter contract without a database.
- Cover scalar, blank/null, wildcard, explicit operator, list, map and logical
  group dispatch. Characterize surprising behavior rather than silently fix it.
- Cache operator lookup and simplify scalar dispatch without changing reflective
  invocation or its exception wrapping.
- Compare all common-module public JVM signatures before/after and compile every
  module against the current reactor sources.

Acceptance: all common tests pass; no common public JVM signature changes; every
module compiles; no production dependency, coordinate or module changes.

### 2. Persistence adapter protection (complete)

- Add offline MyBatis-Plus wrapper assertions and JPA integration coverage using
  an isolated database after checking dialect-sensitive expectations.
- Cover nested groups, dates, enums, property paths and pagination.
- Retain existing MySQL integration tests; make their execution/environment
  explicit without discarding fixtures or accidentally changing test discovery.

Acceptance: representative adapter behavior has assertions, the offline command
is documented, and real-MySQL tests remain independently runnable.

### 3. Document resource management (complete for selected APIs)

- Add generated, temporary PDF/Word/Excel fixtures through existing public APIs.
- Clarify stream ownership and preserve caller-visible ownership behavior.
- Fix leaks on exceptional paths and extract duplicate response-header handling
  internally only where formats have identical semantics.

Acceptance: successful and failing paths are tested; public signatures, document
output semantics and caller stream ownership remain compatible.

### 4. Build and compatibility automation (complete; hosted CI pending)

- Add repeatable API comparison against an explicitly chosen released baseline.
- Check Java 8 bytecode and mixed Java/Kotlin test discovery.
- Evaluate CI/profile behavior and publish checks before changing build defaults.
- Leave dependency slimming, library upgrades and version changes for separately
  approved work: downstream projects may rely on inherited dependencies.

Acceptance: compatibility checks are reproducible and do not deploy artifacts.

### 5. Redis task scheduler (separate design gate)

Document the current delivery semantics before changing execution, retries,
shutdown or Redis keys. Any stronger delivery guarantee needs a separate design,
migration decision and isolated Redis integration tests.

## Validation record

Maven is available through the installed IDE even though it is not on PATH:

```bash
MAVEN="$HOME/.local/share/JetBrains/Toolbox/apps/intellij-idea/plugins/maven/lib/maven3/bin/mvn"
"$MAVEN" -B -o -pl common test
"$MAVEN" -B -o -DskipTests compile
```

Initial baseline at commit `431b0e6`:

- All 11 existing common HTTP tests pass.
- All 12 reactor projects (parent plus 11 modules) compile with Java 17.
- The initial incremental build contained 67 class files, including two stale
  Kotlin-generated classes. For an accurate baseline, `HEAD` sources were
  exported into a temporary directory and compiled cleanly. Both clean builds
  contain 65 class files.
- Full root tests are not a safe offline validation command: the existing
  integration modules connect to a configured external MySQL database.

Batch 1 results:

- Added 50 filter contract cases; all pass against both the original `431b0e6`
  sources and the refactored sources.
- All 61 common tests pass (50 filter cases plus 11 existing HTTP tests).
- A root `clean compile` succeeds for all 12 reactor projects.
- `javap -protected -s` output is identical for all 65 common class files against
  the clean original build. Every common class has Java 8 major version 52.
  This checks JVM signatures, not all behavioral or Kotlin metadata compatibility.
- Operator lookup no longer allocates a values array and stream for each query;
  scalar dispatch uses guard clauses. Reflective invocation remains unchanged.
- Preserved null-token lookup (`Fuzzy`), Unicode blank handling, exact token
  matching, adapter argument identity and reflective exception wrapping.
- Tests observe the public `ParseStrategy` adapter callbacks with a mock at the
  persistence boundary; they do not inspect parser internals.
- No POM, artifact version, production dependency or module changes. Existing
  external-MySQL integration tests were not run or modified.

Batch 2 results:

- Added 11 JPA integration cases against a unique H2 in-memory database through
  the public service and a real Spring Data repository. Fixtures roll back per
  test; the factory drops the schema on close.
- Added 28 MyBatis-Plus parser/naming cases and 2 service pagination/sorting cases.
  Wrapper tests assert actual SQL segments and bindings; service tests mock only
  the mapper/database boundary.
- Coverage includes map/list logical groups, nested groups, dates, enum names,
  association paths, nulls, wildcard differences, bound values and pagination.
- Reused `NameUtil.humpToUnderline` behind the existing public MyBatis-Plus method
  instead of keeping two identical naming implementations. Old method remains.
- All 102 selected tests pass (61 common, 11 JPA, 30 MyBatis-Plus). All 41 new
  adapter cases also pass against clean original `431b0e6` sources with only the
  test files and test-scope H2 dependency added.
- `common`, `jpa`, and `mybatis-plus` public/protected JVM signatures are unchanged
  relative to the start of batch 2 (65, 13 and 13 class files respectively).
  All checked class files remain Java 8 major version 52.
- All 12 reactor projects pass root `clean compile`.
- The only dependency addition is H2 with test scope in `jpa`. Production
  dependencies, coordinates and versions are unchanged.
- `docs/testing.md` records the offline test selection and separate commands for
  disposable MySQL integration databases. Original MySQL tests/configuration and
  root test discovery remain unchanged; those MySQL tests were not executed.
- H2 is not proof of MySQL parity; MyBatis-Plus SQL tests do not execute a database.

Batch 3 results:

- Added 18 generated-document cases: 4 PDF, 5 Word, 9 Excel. Output is parsed back
  through the actual document libraries rather than checked as raw ZIP bytes.
- Word now closes an unreturned document when filling, writing or output closing
  fails. Successful exports still return an open caller-owned document, and
  failed fill callbacks still leave caller output open. Cleanup failures are
  suppressed on the original exception rather than replacing it.
- Multi-sheet Excel writers now use try-with-resources. Supplier failures trigger
  cleanup; a cleanup failure is suppressed without hiding the supplier failure.
  Successful sheet order, content and response output closure are preserved.
- PDF loading uses try-with-resources so extraction failures release the loaded
  document. Caller input remains open, and invalid PDFs still return empty text.
  PDF failure-path resource closure is structurally guaranteed; the PDF tests
  cover output and caller ownership, not an injected failure after document load.
- `ExcelClassExport.setRes` delegates to the identical existing Excel header
  utility. The overridable public method and emitted headers remain unchanged.
- All 120 selected library tests pass. Running the 18 new tests against clean
  `431b0e6` sources produces precisely 5 expected regression failures (3 Word,
  2 Excel); the other 13 pass against both implementations.
- All 12 reactor projects pass root `clean compile`. Public/protected JVM
  signatures are identical for PDF (2 classes), Word (8) and Excel (22) against
  the batch baseline, and class files still target Java 8 major version 52.
- No production dependencies or versions were changed.

Stream ownership retained by the tested entry points:

| Entry point | Input | Output / returned document |
| --- | --- | --- |
| PDF read/download | Caller retains input | Download output is left open |
| Word stream export | POI closes template while loading | Output closes on success; returned document stays open |
| Word fill failure | Template already consumed | Output stays open; unreturned document now closes |
| Excel class read | EasyExcel closes input | N/A |
| Excel template fill | EasyExcel closes input | EasyExcel closes output |
| Excel multi-sheet | N/A | Writer closes output, including supplier failure |

Deferred behavior issues discovered during testing:

- Dynamic `ExcelExport` default column-width handler throws an unsupported-operation
  exception with EasyExcel 3.1.0. The success test uses a caller-supplied concrete
  width handler; changing the default is a separate behavior fix.
- The list-template Excel overload currently catches/prints callback exceptions;
  tests preserve that behavior. It is not silently changed to throw.
- Constructor failures, classpath-template ownership, image streams, advanced
  merging and every EasyExcel fill overload are not exhaustively tested here.
  This batch does not claim all document paths are leak-free.

Batch 4 results:

- `scripts/verify.py` builds isolated snapshots of an explicit trusted baseline and
  current source/POM inputs, including uncommitted/new source files. It avoids
  existing module targets and `maven-repo/`; no install/deploy goals are used.
- All nine library modules (157 classes) match the initial `431b0e6` baseline's
  public/protected JVM signatures exactly and use Java 8 major version 52.
- The current snapshot compiles every module's production and test sources with
  `-DskipTests clean test-compile`, without running private-MySQL tests.
- The parent POM now explicitly configures Kotlin test source directories at
  `process-test-sources`. A new `src/test/kotlin` test initially failed discovery
  with the original configuration, then passed after the fix. A second behavior
  test verifies the historical `src/test/java` mixed source path.
- The verification command passes all 122 selected Java/Kotlin tests and requires
  both Kotlin suite reports. Eleven Python gate tests cover missing/skipped/failed
  suites, empty builds, wrong bytecode, API changes, source snapshots and failures.
- Added read-only GitHub Actions automation with an explicit pinned baseline,
  manual baseline input and failure-report uploads. Local end-to-end execution
  passes; GitHub-hosted execution is unverified until changes are pushed.
- `mvn -Pci validate` confirms the old profile still includes all 12 reactor
  projects. Its defaults are unchanged; new automation uses explicit selection.
- `docs/verification.md` explains commands, baseline trust, strict equality and
  limitations (including Kotlin metadata and Java 8 runtime/API availability).
- No production dependencies, coordinates, versions or release configuration
  changed. Test compilation now discovers existing Kotlin integration tests;
  they remain external-MySQL tests and were compiled but not executed.

Batch 5 remains a separate design gate, not implemented. This plan records
repository work only; it does not configure a remote issue tracker or create
remote issues.
