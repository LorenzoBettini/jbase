This example uses Java 25 and the _xtext-maven-plugin_ to compile a Jbasescript
file. The Jbase reactor builds the language artifacts used by the plugin and
runs the client's tests.

To build just the client and its reactor dependencies, run this command from the
repository root.

```sh
./mvnw -f jbase.releng/pom.xml clean verify -pl :jbase.example.client.maven -am
```
