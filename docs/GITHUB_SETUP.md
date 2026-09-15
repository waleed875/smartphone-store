# Publish to a NEW private GitHub repository

The assistant has NOT created a remote repository, pushed commits, or run GitHub Actions.
The connected GitHub actions in this session exposed read operations only. The separate
smartphone-store-professional-dashboard repository was not modified.

## Windows prerequisites

Install Git and GitHub CLI if they are not already installed:

```powershell
winget install --id Git.Git -e
winget install --id GitHub.cli -e
```

Open a NEW PowerShell window after installation, then authenticate using your browser:

```powershell
gh auth login
```

Never send an access token or password in chat. The publish script uses your own local
GitHub CLI session and checks which account is signed in.

Set your Git commit identity if it is not already configured. Use your own name and email
(or the no-reply address displayed in your GitHub email settings):

```powershell
git config --global user.name "YOUR NAME"
git config --global user.email "YOUR GITHUB COMMIT EMAIL"
```

## Publish

Extract the ZIP, open PowerShell in the `smartphone-store` root, and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\Publish-GitHub.ps1
```

This process-specific execution-policy setting does not change machine policy.
Review the script before running it. It will:

1. Check Git, GitHub CLI, authentication and commit identity.
2. Refuse to overwrite an existing repository or existing Git working copy.
3. Stage source files only, applying `.gitignore` and checking staged path names.
4. Show a change summary and request the explicit local confirmation `PUBLISH`.
5. Create `YOUR_ACCOUNT/smartphone-store-accounting` with PRIVATE visibility and push.
6. Print the actual repository URL. No force push is used.

You must inspect source content for secrets yourself; path checks are NOT a secret scanner.

To choose a different NEW repository name:

```powershell
.\scripts\Publish-GitHub.ps1 -RepositoryName smartphone-store-accounting-dev
```

If publication fails after `git init`, do not delete an existing repository to retry.
Inspect `git status` and `git remote -v`. The script intentionally refuses to guess how
to repair pre-existing history. For a newly initialized local copy with no remote,
review the staged diff, commit if needed, then use:

```powershell
gh repo create smartphone-store-accounting --private --source=. --remote=origin --push
```

Run that command only after confirming the remote repository does not already exist.
For an EXISTING remote, clone it separately and use a review branch instead of forcing a push.

## What GitHub Actions does

`Build and test` runs on push, pull request and manual dispatch:

- Linux: Node 24, frontend typecheck/build, Java 21, Maven, PostgreSQL 18.
- The integration tests use an isolated disposable database, not the store database.
- Frontend `dist` is packaged as static resources inside the Spring Boot JAR.
- Java unit checks plus 12 PostgreSQL integration scenarios are configured.
- Windows: domain checks and PowerShell parser checks; no GitHub publication is executed.
- Artifact after SUCCESS: `smartphone-store-server-v0.2`, containing a runnable JAR.

The initial dependency lock is generated during installation and uploaded with test reports.
Commit the successfully resolved `frontend/package-lock.json` after reviewing it; later
runs automatically use `npm ci`. Direct versions are pinned, but transitive reproducibility
is incomplete until this real lockfile exists. No lockfile has been fabricated.

This workflow does NOT build a complete Windows Setup.exe, bundle PostgreSQL/Java,
install services, sign executable files, publish GitHub Pages, or expose a remote API.

## References

- https://cli.github.com/manual/gh_repo_create
- https://docs.github.com/en/actions/tutorials/build-and-test-code/java-with-maven
- https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers
