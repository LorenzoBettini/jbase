# Developing Jbase

This guide covers building Jbase, running its tests, and checking focused or
aggregate JaCoCo coverage. Run the commands from the repository root. The
repository uses Java 21 and its Maven wrapper, `./mvnw`; the Tycho reactor
entry point is `jbase.releng/pom.xml`.

## Repository layout

| Path | Purpose |
| --- | --- |
| `jbase/` | Main language grammar and implementation |
| `jbase.tests/` | Core language regression tests |
| `jbase.ui/`, `jbase.ui.tests/` | Eclipse UI integration and tests |
| `jbase.testlanguage/` and related projects | Test languages and infrastructure |
| `jbase.example.*` | Language examples and their tests |
| `domainmodel/` | Domain model example and tests |
| `jbase.tests.report/` | Aggregate JaCoCo report for runtime and UI code |
| `jbase.coverage/` | Opt-in focused JaCoCo report and coverage check |
| `jbase.targetplatform/` | Eclipse target platform used by Tycho |

## Coding and source conventions

Keep Java source formatted with tabs, UTF-8, and no trailing whitespace; lines
at or below 100 characters are preferred where practical. The source baseline
is Java 21. Prefer AssertJ in tests, and avoid changing the Java version or
adding dependencies unless required.

Do not edit generated sources directly. The main grammar is
`jbase/src/jbase/Jbase.xtext`; its EMF types are managed in
`jbase/model/custom/Jbase.ecore` and `Jbase.genmodel`. When a grammar change
introduces AST types, update those model files and regenerate through the
owning MWE2 workflow. Inspect generation output for ambiguity warnings and
resolve new ones. Xtend changes must be recompiled through the Xtend compiler.

Keep local bundle dependencies declared consistently in Maven POMs and OSGi
manifests. Also check `build.properties`, feature requirements, and target
platform requirements when changing bundle dependencies.

For language-feature changes, add focused tests for applicable parsing,
diagnostics, complete generated Java, compilation, runtime behavior, and
serialization. Update `jbase.tests/src/jbase/tests/AllJavaFeaturesTest.java`
and the relevant files in `docs/`. Keep implementation and test-class
references in feature documentation current. When a feature listed in
`UNSUPPORTED_JAVA_FEATURES.md` is implemented, mark it solved with an
explanation rather than removing the entry.

## Running tests

Use Maven's `verify` phase to run Tycho tests. For example, from the repository
root, run the core regression tests with:

```sh
./mvnw -B -f jbase.releng/pom.xml verify -pl :jbase.tests -am \
  -DskipMWE2 -DskipXtend \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

Replace `:jbase.tests` with the affected test project's artifact ID, such as
`:jbase.ui.tests`, `:jbase.example.jbasescript.tests`, or
`:org.eclipse.xtext.example.domainmodel.tests`. The `-am` option also builds
the selected project's Maven dependencies; those dependencies can include
other test projects.

To run one test class while developing, add `-Dtest`:

```sh
./mvnw -B -f jbase.releng/pom.xml verify -pl :jbase.tests -am \
  -Dtest=JbaseCompilerTest -DskipMWE2 -DskipXtend \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

Replace `JbaseCompilerTest` with the test class name and select its test
project. A single-class run is a focused check; run the affected test suites
before considering a change fully verified.

The skip flags reuse generated MWE2 and Xtend sources. Omit `-DskipMWE2` after
changing a grammar, model, or MWE2 workflow, and omit `-DskipXtend` after
changing Xtend sources. For a fresh checkout or when both generators must run,
use:

```sh
./mvnw -B -f jbase.releng/pom.xml verify -pl :jbase.tests -am \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

Regenerate sources through their owning workflow rather than editing generated
files. Avoid `clean` when relying on existing generated sources.

UI tests need a working display. On headless Linux, if `xvfb-run` is available,
run the selected UI build with:

```sh
env -u WAYLAND_DISPLAY -u XDG_SESSION_TYPE GDK_BACKEND=x11 \
  xvfb-run -a -s "-screen 0 1920x1080x24" \
  ./mvnw -B -f jbase.releng/pom.xml verify -pl :jbase.ui.tests -am \
  -DskipMWE2 -DskipXtend \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

Inspect test output and the selected projects' `target/surefire-reports/`
directories for unexpected exceptions, including when Maven succeeds.

## Focused JaCoCo coverage

The `jbase.coverage` project runs an independent Ant-based JaCoCo report and
check. It has no test-project dependencies, so `-am` builds only the selected
test project's dependencies and this report project. Activate both the
`jacoco` profile (to collect execution data) and `coverage-focused` (to report
and check it).

For example, to measure classes in `jbase` exercised by `jbase.tests`:

```sh
rm -f jbase.tests/target/jacoco.exec
./mvnw -B -f jbase.releng/pom.xml verify \
  -Pjacoco,coverage-focused \
  -pl :jbase.tests,:jbase.coverage -am \
  -Dcoverage.bundle=jbase \
  -Dcoverage.exec.files=jbase.tests/target/jacoco.exec \
  '-Dcoverage.classes=jbase/compiler/YourChangedClass*.class' \
  -DskipMWE2 -DskipXtend \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

Replace `YourChangedClass` with the production class being checked. Patterns
are relative to that bundle's `target/classes`; include nested classes (for
example, `MyClass*.class`) and every changed production class. Multiple
comma-separated execution files can be provided in `coverage.exec.files`.
The report fails if the bundle, selected classes, or any requested execution
file is missing.

The available properties are:

| Property | Meaning |
| --- | --- |
| `coverage.bundle` | Production project directory under the repository root |
| `coverage.exec.files` | Comma-separated test `jacoco.exec` paths, relative to the repository root |
| `coverage.classes` | Ant-style class-file patterns under the production bundle's `target/classes` |
| `coverage.excludes` | Optional Ant-style class-file exclusions |
| `coverage.instruction.minimum` | Required JaCoCo instruction coverage ratio; defaults to `1.00` |
| `coverage.branch.minimum` | Required JaCoCo branch coverage ratio; defaults to `1.00` |
| `coverage.line.minimum` | Required JaCoCo line coverage ratio; defaults to `1.00` |

The default class pattern is `**/*.class`; specify `coverage.classes` to keep
the check focused on the changed production classes. Reports are written to
`jbase.coverage/target/site/jacoco/`. Delete only the selected test projects'
old `target/jacoco.exec` files before a fresh run, so results correspond to
the current tests and class files. A report-only run can reuse existing
execution data by selecting only `:jbase.coverage` and providing the same
coverage properties; it does not rerun tests.

For a UI production bundle, select `:jbase.ui.tests,:jbase.coverage`, set
`coverage.bundle=jbase.ui` and `coverage.exec.files=jbase.ui.tests/target/jacoco.exec`,
and provide a display as described above. For coverage spanning multiple test
projects, list each test project and its execution file.

### Coverage reliability

- JaCoCo can append to existing execution data. Before a fresh run, remove
  only the chosen test suites' `target/jacoco.exec` files.
- Execution data must correspond to the class bytes being reported. Stale
  `.exec` files, mismatched builds, and old reports are not reliable evidence.
- Combined partial-reactor test/report builds should run sequentially, not
  with Maven `-T`. The independent report module relies on reactor order;
  list `:jbase.coverage` with the test module(s) and use `-am`.
- Coverage reports and test results are separate checks. A report produced
  after a failed test run is diagnostic rather than final verification.
- If an existing larger class has unrelated uncovered branches, the limitation
  should be documented precisely, including the uncovered code and measured
  coverage. A lower threshold or narrower class pattern must not silently
  substitute for checking changed code.
- The reporter detects missing execution files and empty class selections,
  but cannot itself prove that execution data is fresh.

## Aggregate coverage and full verification

To run the runtime and UI suites and generate the aggregate report:

```sh
./mvnw -B -f jbase.releng/pom.xml verify -pl :jbase.tests.report -am -Pjacoco \
  -DskipMWE2 -DskipXtend \
  -Dtycho.localArtifacts=ignore -Djgit.dirtyWorkingTree=ignore
```

The UI display requirement applies to this command as well. The aggregate
report is written to
`jbase.tests.report/target/site/jacoco-aggregate/`. Aggregate coverage and
focused class coverage are different measurements.

For full-reactor verification, including source generation, run:

```sh
./mvnw -f jbase.releng/pom.xml verify
```
