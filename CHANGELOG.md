# Changelog

What each version brings, newest first. A version is released when its signed tag `v<version>` is in this repository.

## 2.1.0

The first release, `de.dappit:iron-common-domain`:

- the records the modules hand each other: jobs, datasources, aggregations and settings;
- the ports to settings, secrets, queues and storage;
- the rules that refuse, held once: the JDBC urls and hosts a datasource may name, the tenant a statement reads, what a grant
  allows;
- the rules for what somebody else wrote: a stored secret is kept only for the address it was given for, a record prints no
  secret and only an address of one strict form, a tenant's or an organisation's name cannot change a path, a name in a
  configuration is an identifier before it is in a statement, and a text that is quoted stays on one line;
- a table filter as a test over names, with a time limit;
- the SQL text of the aggregations, their catalog and the table status;
- one vector in the jar, for a program in another language that must decide a grant alike.

A record's constructors are part of what a release promises. A component added to one within 2.x changes the constructor that takes
them all, and the earlier form then stays beside it.

It carries no adapter and no JDBC driver. Nothing in it is certified.
