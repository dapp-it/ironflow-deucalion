# ironflow-deucalion

[![tests](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/ci.yml)
[![scans](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/scans.yml/badge.svg?branch=main)](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/scans.yml)
<!-- With codeql.yml in the repository, once code scanning is available to it:
[![codeql](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/codeql.yml/badge.svg?branch=main)](https://github.com/dapp-it/ironflow-deucalion/actions/workflows/codeql.yml)
-->

The common domain model of Iron-Flow's open edition. It holds what the modules say to each other: the records
of a job, a datasource or an aggregation, and the ports through which a program reaches its settings, secrets, queues and
storage. It also holds, once, the rules more than one of them must apply the same way: which JDBC url and which host a
datasource may name, which tenant a statement reads, what a resource grant allows. Plain Java, no Spring.

**Who it is for:** mainly Iron-Flow's own repositories, which share these records and ports; a stranger can use the rules
that refuse, such as the one for JDBC urls below.

## An example

Check a JDBC url that somebody else wrote, before a driver reads it. The class is in `de.dappit.iron.model`:

```java
JdbcUrlAllowlist.require("jdbc:postgresql://db:5432/sales?sslmode=verify-full", "sales");

String reason = "";
try {
    JdbcUrlAllowlist.require("jdbc:postgresql://db:5432/sales?socketFactory=x.Y", "sales");
} catch (JdbcUrlAllowlist.Refused refused) {
    reason = refused.getMessage();
}
```

The first url passes. The second one is refused, because `socketFactory` makes the PostgreSQL driver load a class: `reason` names
the parameter, and never its value. The second argument is your name for the datasource; a refusal names it.

## How to add it

**Your own program must run on Java 25** or later. The library's classes are built for it, and an older Java refuses to load them.

```xml
<dependency>
    <groupId>de.dappit</groupId>
    <artifactId>iron-common-domain</artifactId>
    <version>2.1.0</version>
</dependency>
```

No registry holds it. You build it from its signed tag, `v<version>`, and install it into your local Maven repository. As long
as the tag is not here, that version is not released. Clone [ironflow-omphalos](https://github.com/dapp-it/ironflow-omphalos)
beside this repository, at its signed tag for the version that `<parent>` names in [pom.xml](pom.xml).
Then, in the folder of this repository, with JDK 25 and Maven 3.10.0 or later:

```bash
(cd ../ironflow-omphalos && mvn -B -ntp install)
mvn -B -ntp install
```

## What it is

Every package below is under `de.dappit.iron`:

- **The records**, `model`, `api` and `graphql.dto`: jobs and their table runs, datasource entries, Iceberg and object-store
  settings, aggregations, and the settings a program reads at run time. `model.SecretComponents` prints a record with `***`
  for each component and each key of a map in it whose name says it holds a secret. An address in it is printed only as far as
  it has one strict form, without its password and without the value of a parameter that holds a secret; of any other address
  you see its origin or `<address withheld>`, and the latter for one above 4096 characters.
- **The ports**, `port`: `SecretsProvider`, `JobQueue`, `BlobStorePort`, `IngestionJobPort`, `AppSettingsPort` and the others.
  No signature names a vendor's type. A scoped operation a provider does not implement is refused by name, never answered
  from the platform's own scope.
- **The SQL text**, `query`: the aggregation planner and its statements, the aggregate catalog, the table status.
- **The rules that refuse**:
  - `model.JdbcUrlAllowlist` and `model.JdbcHostAllowlist`: the parameters, and the hosts, a registered datasource may name;
  - `tenancy`: every tenant's statement carries its tenant, and a schema statement is one of a named list.
    `TenantScopedSql` reads a statement as PostgreSQL does and refuses it unless the tenant's condition holds for every row
    it reads or writes: an `OR` beside the condition, a `NOT` before it, a half of a `UNION` or a second statement without
    it, a condition that stands only in a sub-select. What it cannot read it refuses. Two things it does not judge: a
    sub-select inside an expression of a query that has the condition, and which table of a join the condition names;
  - `model.IcebergRegistration`: a stored client secret, or a stored key of an object store, is kept only for the address it was
    given for. When the mode, the token address, the catalog address or the client id changes, or the endpoint or the provider
    of the store, the secret is asked for again and the refusal names what changed. A new datasource does not use a secret
    that is already stored under its id;
  - `tenancy.OwnerName`: the name of a tenant or an organisation holds no `(`, `)`, `/`, `%`, `\`, `?`, `#` and no control
    character, and it is not `.` or `..`;
  - `query.DimensionAggregationPlanner`: every name a configuration puts into a statement is an identifier, or the plan is refused;
  - `model.HopTrust` and `util.EgressTrust`: whom a connection trusts;
  - `model.GrantMatcher`: what a resource grant allows;
  - `model.TargetType` and `api.TablePolicyOverrides`: an entry that names a database type nobody knows is refused with the
    types there are, and a table that asks for the retired policy `NATIVE_EXTRACT` is refused with the policies there are;
  - `util.SqlDialect`: a server that calls itself MySQL and does not answer whether it is StarRocks is not taken for either:
    the caller gets an exception, and the next call asks the server again.
  - `util.TableFilterRegex`: a table filter is a regular expression of a bounded length.
- **One vector in the jar**, beside the class it pins: `de/dappit/iron/model/grant-vectors.json`. A program in another
  language replays it, so that it decides alike.
- **Its tests**, under `src/test`. With them run the guards of
  [ironflow-omphalos](https://github.com/dapp-it/ironflow-omphalos): one licence, open poms, the file registry, and
  human dignity first.

The artifact is `de.dappit:iron-common-domain`. The Java packages are under `de.dappit.iron`. It brings Jackson, Jakarta Validation, Reactor and SLF4J. It publishes no test-jar.

## What you must do yourself

- **Give no organisation the name of a tenant.** `OrgContextPort.vaultScope` names an organisation alone by its name, and a
  tenant alone by its name. An organisation `acme` and a tenant `acme` would therefore share one scope, and with it their
  secrets and settings. The library sees one name at a time and cannot notice this.
- **Match a table filter with a time limit.** `TableFilterRegex.require` judges the form and the length of a filter, not the
  time it takes: `(.*a){20}` passes, and one match of it may not end. `TableFilterRegex.matching` gives you the filter as a
  test over names with a limit of one second for all of them. It looks at the clock whenever the pattern reads the name, so a
  pattern of many groups that read nothing is outside it: take filters only from people you let use your processor.
- **Put a text somebody else wrote through `util.OneLine`** before you log it, as the messages of this library do.

## What it is not

- Not a service and not an adapter: it opens no port, and an adapter for a secret store, a queue or a cloud's storage is a
  library of its own.
- No JDBC driver is shipped: the program brings its own. The tests take two, to compare the url rules with what they read.
- Not a credential store: `SecretsProvider` is the port to one.
- Not a copy of Iron-Flow's history: this repository starts from one snapshot of its files.
- No secret, key or credential is kept here, and no workflow publishes to a public transparency log.
- Nothing in this repository is called secure, certified or compliant.

## Build and test

You need JDK 25 (the workflows use Eclipse Temurin) and Maven 3.10.0 or later, which the open parent requires.

```bash
(cd ../ironflow-omphalos && mvn -B -ntp install)
mvn -B -ntp verify
```

The library builds on the open parent `de.dappit:iron-open-parent` 2.1.1 of ironflow-omphalos. Its pom names no
registry for the parent, so Maven reads it from your local repository: the first command installs it there, from a
clone of ironflow-omphalos beside this one.

On GitHub, the `tests` workflow runs the same through the reusable workflow of ironflow-omphalos, named by one commit of
it, which first builds the open parent and the guards from that same commit, so no registry is asked for them. A run
that executed fewer tests than the floor in `.github/workflows/ci.yml` is red, even when Maven
reports success. Human dignity's scan runs in the same workflow, from omphalos too. Every action a workflow uses is
pinned to one commit, and the workflow token can only read. CodeQL comes in when code scanning is available to this
repository.

No workflow publishes the library yet: the pom names no `distributionManagement` until a release job exists.

Releases follow semantic versioning. A version is released when its signed tag `v<version>` is in this repository.
[CHANGELOG.md](CHANGELOG.md) says what each one brings.

## Licence

Apache License 2.0. The full text is in [LICENSE](LICENSE) and the notices are in [NOTICE](NOTICE).

## Reporting a vulnerability

Please do not open a public issue for a security problem. Report it privately through GitHub's private vulnerability
reporting, as [SECURITY.md](SECURITY.md) describes.

## Contributing

Changes reach the default branch only through a pull request with an approving review and green required checks (a code
owner's review once the maintainers' team is named); nobody force-pushes it or deletes it. Release tags are signed.
