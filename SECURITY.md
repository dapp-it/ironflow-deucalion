# Security policy

## Reporting a vulnerability

Please do not report a security problem in a public issue, discussion or pull request: those are visible to everyone
before a fix exists.

Report it through GitHub's private vulnerability reporting instead: on this repository's page, open the
**Security and quality** tab (on some pages it is called **Security**) and choose **Report a vulnerability**. Only you
and the maintainers of this repository see the report. When a fix ships, the report can become a published security
advisory. GitHub describes the steps in
[Privately reporting a security vulnerability](https://docs.github.com/en/code-security/security-advisories/guidance-on-reporting-and-writing-information-about-vulnerabilities/privately-reporting-a-security-vulnerability).

## What helps us

- what an attacker gains, and under which conditions;
- the smallest steps that show it;
- the commit or release you tested;
- whether the problem is already known anywhere in public.

## Scope

This repository: a JDBC url, a host or a schema statement one of its allowlists admits although its rule refuses it; a tenant's read or write that is answered from the platform's scope or another tenant's; a resource grant
that allows more than its text says; a peer trusted beyond the trust its record declares; a credential one of its records or
refusals prints; a stored secret it uses for an address the secret was not given for; and a workflow, scanner or hook of this repository that runs
more, or with more rights, than it says. A problem in
another Iron-Flow repository is reported in that repository. A problem in a third-party library goes to that
library's maintainers; tell us as well if an Iron-Flow repository is affected.

## What a deployment must see to

- An organisation and a tenant must not have the same name. Each of the two alone is a scope by its name, so an organisation
  `acme` and a tenant `acme` share one scope, its secrets and its settings.
- A table filter matched in your own code needs a time limit. `TableFilterRegex.matching` has one, except for a pattern of many
  groups that read no character.

## Supported versions

Only the latest release receives security fixes. A version is released when its signed tag `v<version>` is in this
repository.
