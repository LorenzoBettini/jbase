# Releasing Jbase

Run these commands from the repository root. Use Java 21 and the Maven wrapper.
Before starting, check that the version in
[`jbase.parent/ant/increment_versions.ant`](jbase.parent/ant/increment_versions.ant)
matches the version being released. The release build needs SSH push access to
[`jbase-releases`](https://github.com/LorenzoBettini/jbase-releases).
Run the normal verification build first, since `release-composite` skips tests:

```sh
./mvnw -f jbase.releng/pom.xml clean verify
```

## Publish the composite Eclipse update site

To build just the update site and its reactor dependencies for inspection, run:

```sh
./mvnw -f jbase.releng/pom.xml verify -pl :jbase.site -am
```

Tycho writes the repository to `jbase.site/target/repository`.

The release profile uses `p2composite-maven-plugin:0.0.1-SNAPSHOT`. From the
p2utils checkout, use Maven 3.9.9 or later to install the plugin into the local
Maven repository used by Jbase:

```sh
mvn install
```

Return to the Jbase repository root and run:

```sh
./mvnw -f jbase.releng/pom.xml -Prelease-composite clean deploy
```

The plugin clones the `master` branch of `jbase-releases`, copies the Tycho-built
repository into `releases/<qualifiedVersion>`, and replaces the contents of
`latest/` with the same repository. It updates the root, `updates/<major>.x`,
and `updates/<major>.x/<major>.<minor>.x` composites, preserves previous
releases, and pushes a Git commit with the site changes.
Check the published site at <https://lorenzobettini.github.io/jbase-releases/>.

### Preview the composite release

Run the full release build in dry-run mode:

```sh
./mvnw -f jbase.releng/pom.xml -Prelease-composite clean deploy \
  -Dp2composite.deploy.dryRun=true -Dshow
```

To preview only the site and the reactor projects it depends on, use:

```sh
./mvnw -f jbase.releng/pom.xml -Prelease-composite -pl :jbase.site -am clean deploy \
  -Dp2composite.deploy.dryRun=true -Dshow
```

The plugin fetches the existing site and prepares the result in
`jbase.site/target/p2-staging` without committing or pushing. The optional
`-Dshow` flag logs the name, staging directory, and resulting child
locations for each updated composite.

## Upload Maven artifacts to Central

The composite update site is built from the snapshot/qualifier versions. After
publishing it, remove those qualifiers for the Maven artifacts:

```sh
ant -f jbase.parent/ant/increment_versions.ant set-version-release
```

Review the version changes before uploading. Configure a Central Portal user
token in Maven's `settings.xml` under the server ID `central`, then run:

```sh
./mvnw -f jbase.maven.releng/pom.xml -Psonatype-oss-release clean deploy
```

The Central Publishing Maven Plugin uploads a bundle for validation. It does
not publish the bundle automatically. Review the validated deployment in the
[Central Portal](https://central.sonatype.com/publishing/deployments) and publish
it there when ready.
