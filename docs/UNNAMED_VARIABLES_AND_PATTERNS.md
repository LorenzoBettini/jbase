# Unnamed variables and patterns

Use `_` to discard values from local declarations, both kinds of `for` loop,
resources, catch parameters, lambda parameters, and type patterns. Each
declaration still performs its usual work. For example, an initializer runs
and a try-with-resources declaration closes the resource. Multiple declarations
in the same scope may use `_`. A reference to `_` is an error. Unnamed block
locals and basic `for` initializers require an initializer.

```java
int _ = queue.remove(), _ = queue.remove();
java.util.function.IntBinaryOperator select = (_, _) -> 1;
```

A bare `_` in a record pattern matches any component value, including
`null`. Typed forms such as `String _` retain the type test. Assuming an
external record `Point(int x, int y)`:

```java
if (value instanceof Point(int x, _)) System.out.println(x);

int kind = switch (value) {
    case String _, Integer _ -> 1;
    case Point(_, _) -> 2;
    default -> 0;
};
```

Arrow rules and colon groups can both list alternatives. A shared `when`
guard follows the last pattern. The patterns in a multi-pattern label may use
`_` or record patterns whose components introduce no named bindings.

See the Java 25 [language guide](https://docs.oracle.com/en/java/javase/25/language/unnamed-variables-patterns.html)
and the [regression tests](../jbase.tests/src/jbase/tests/JbaseUnnamedVariablesTest.java).
