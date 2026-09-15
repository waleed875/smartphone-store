# Phase 3a verification record

## Baseline already on GitHub

Repository: `waleed875/smartphone-store`.
Base: `3bb3c643cd0f4764b5ff1a0ae7e17f536bd33c45`.
GitHub Actions run: `34945478859`, completed successfully.

The baseline log shows 13 JUnit tests (12 PostgreSQL integration tests and one test invoking 26 independent domain checks), zero failures, errors or skipped tests. React typechecking/build and Maven packaging succeeded. Windows checks covered domain rules and PowerShell parsing, not the application GUI or installer.

## Checks run on this new local change

- All seven new Java main-source files compiled with Java 21 against the actual baseline server JAR classes and its 87 runtime dependency JARs.
- 45 checks passed for exact arithmetic, input constraints, phone normalization, unambiguous request hashing and real Spring method-security proxies.
- The security test uses service doubles, so it verifies permission expressions, not SQL, HTTP or transactions.
- 35 frontend exact-money/Arabic-input checks passed. The pure money module passed strict TypeScript compilation.
- Nine TypeScript/TSX files passed syntax/transpilation checks. Arabic translation references were checked.
- The two changed existing UI files were reconstructed from the repository and their Git blob hashes verified before editing.

## Not verified

Fifteen new PostgreSQL integration tests and a JUnit wrapper have been added but their Maven/PostgreSQL execution has NOT occurred. No Maven, database server, Docker or installed React dependencies were available locally. The baseline packaged runtime enabled Java compilation, not a full build of this change.

Full frontend typechecking/build, browser rendering, HTTP integration, new Flyway migration execution, Windows GUI, physical phone camera and printer tests have not been performed. No production readiness claim is made.

## Publication state

The branch `feature/purchasing-drafts-v0.3` was created at the unchanged base commit. The tool blocked the subsequent source-tree upload. No source commit or pull request was published. This package is a local patch only; successful baseline Actions do not validate it.

## Scope

Suppliers and purchase drafts only. No receiving, inventory movements, payments, supplier debts, journal posting, taxes or supplier statement are added by these draft workflows. Apply and test on a disposable development database first.
