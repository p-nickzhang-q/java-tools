# Testing without the private MySQL server

Run the library tests from the repository root:

```bash
mvn -B -pl common,jpa,mybatis-plus,pdf,word,excel -am test
```

This selects the library modules with automated tests and their dependencies,
including `map-to-sql`, plus the parent.
It does not select the separate `jpa-test` or `mybatis-plus-test` modules.
After dependencies have been downloaded, add `-o` to run Maven offline.

If Maven is not on PATH on this machine:

```bash
MAVEN="$HOME/.local/share/JetBrains/Toolbox/apps/intellij-idea/plugins/maven/lib/maven3/bin/mvn"
"$MAVEN" -B -o -pl common,jpa,mybatis-plus,pdf,word,excel -am clean test
```

## Coverage and isolation

- `common`: filter parser adapter contracts, Java/Kotlin DSL usage in both test
  source directories, and HTTP requests against a local MockWebServer. No remote
  HTTP service is needed.
- `jpa`: public `BaseFilterService` queries through a real Spring Data repository,
  Hibernate and a uniquely named H2 in-memory database. Each test rolls back its
  fixture transaction. The database schema is dropped when the factory closes.
  No Spring Boot application or external datasource configuration is loaded.
- `mybatis-plus`: real `FilterParser`/`QueryWrapper` SQL and bound parameter
  assertions, and `CommonService` pagination at the mapper boundary. No database
  connection is created. These tests do not validate execution in MySQL.

- `pdf`, `word`, `excel`: generate minimal documents in memory and read the output
  with PDFBox/POI/EasyExcel. Tests cover content, headers and stream ownership;
  failure tests exercise Word callbacks/writes and Excel multi-sheet suppliers.
  No binary fixtures, Office installation or hard-coded workstation paths are
  required. The old manual demonstration classes remain unchanged.

H2 is a `test`-scope dependency of `jpa`; it is not a runtime/transitive dependency
for consumers. H2 checks provider/query integration, not MySQL dialect parity.
The tests intentionally preserve current adapter differences, including wildcard
and date-boundary handling; they do not claim both adapters have identical SQL
semantics. Repeated use of a single `FilterParser` instance and the separate
`map-to-sql` SQL-generation API are outside this batch's coverage.

## Existing MySQL integration modules

The original integration tests remain unchanged. They use the database configured
in their own `src/main/resources/application.yml` and write/delete fixture rows;
run only against a disposable test database, never production.

For example, override the datasource with Spring Boot environment variables:

```bash
export SPRING_DATASOURCE_URL='jdbc:mysql://localhost:3306/zh_tools_test'
export SPRING_DATASOURCE_USERNAME='test_user'
export SPRING_DATASOURCE_PASSWORD='replace-with-test-password'
mvn -B -pl jpa-test,mybatis-plus-test -am test
```

Create the disposable MySQL database beforehand. Without overrides these modules
still use their existing private-network configuration. Running `mvn test` at the
root includes them, so it is not the offline test command.

Compile all modules without executing integration tests:

```bash
mvn -B -DskipTests clean compile
```

To compile Java/Kotlin tests in every module without running MySQL tests:

```bash
mvn -B -DskipTests test-compile
```

For isolated builds, strict JVM signature comparison against a trusted Git ref,
Java 8 bytecode checks and test-discovery assertions, use `scripts/verify.py` as
specified in `docs/verification.md`. Its reports go to `target/verification/`.
