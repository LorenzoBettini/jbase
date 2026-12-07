# Unsupported Java features and known compatibility gaps

Last reviewed on 2026-12-07.

This review covers language changes from Java 21 through Java 25 and revisits
the open items from the Java 21 audit. The scope includes expressions, blocks,
statements, local types, anonymous class expressions and relevant lexical forms.
Top-level compilation units, modules and general class and member declarations
belong to the embedding language. The audit uses the Java 25 JLS chapters on
[blocks, statements and patterns](https://docs.oracle.com/javase/specs/jls/se25/html/jls-14.html),
[expressions](https://docs.oracle.com/javase/specs/jls/se25/html/jls-15.html) and
[lexical structure](https://docs.oracle.com/javase/specs/jls/se25/html/jls-3.html).

The Java 25 review compares representative JbaseTestlanguage snippets with JDK 25
`javac` and checks generated Java where relevant. The completed Java 21 items
retain their original regression evidence. Examples that use records, sealed
hierarchies, annotations or inner classes can use Java fixtures compiled outside
Jbase. When implementing a gap, add focused regression tests and update
[AllJavaFeaturesTest](jbase.tests/src/jbase/tests/AllJavaFeaturesTest.java).

## Unsupported permanent features

### [ ] Unnamed variables and patterns

Java 22 made unnamed variables and patterns permanent (JEP 456). Jbase rejects
bare `_` as a record component pattern and multiple patterns in one switch
label. It also reports duplicate variables for repeated `_` declarations in the
same scope and for repeated `_` lambda parameters. See Oracle's
[unnamed variables and patterns guide](https://docs.oracle.com/en/java/javase/25/language/unnamed-variables-patterns.html).

Assuming an external record `Point(int x, int y)`, these forms compile in Java 25:

```java
Object value = new Point(1, 2);
if (value instanceof Point(int x, _)) System.out.println(x);
int kind = switch (value) {
    case String _, Integer _ -> 1;
    default -> 0;
};
int _ = 1;
int _ = 2;
java.util.function.IntBinaryOperator select = (_, _) -> 1;
```

Simple cases such as `value instanceof String _` and `case String _ -> 1;`
preserve the underscore in generated Java and compile on Java 25. An individual
`_` local or lambda parameter compiles as an ordinary named variable. Jbase
accepts both `int _;` and `int _ = 1; System.out.println(_);`. Java requires an
initializer in an unnamed local variable declaration statement and forbids
reading `_`.

### [ ] Other local type declarations

Local enum, record and interface declarations remain unsupported:

```java
enum Choice { ONE }
record Item(int value) {}
interface Marker {}
```

These declarations require host syntax, JVM model inference and validation.
See the completed reusable local class support below.

## Java 25 preview features

### [ ] Primitive types in patterns, `instanceof` and `switch`

Java 25 includes the third preview of this feature (JEP 507), which requires
`--enable-preview`. Jbase rejects primitive targets such as `byte` in
`instanceof` and requires an explicit primitive component pattern to match the
record component's declared type exactly. Its enhanced switch validator rejects
primitive `boolean`, `long`, `float` and `double` selectors. See the
[Java 25 preview specification](https://docs.oracle.com/javase/specs/jls/se25/preview/specs/primitive-types-in-patterns-instanceof-switch-jls.html).

```java
int number = 42;
boolean fits = number instanceof byte;
var point = new Point(1, 2); // Point(int x, int y)
if (point instanceof Point(byte x, int y)) System.out.println(x + y);
long value = 42L;
int result = switch (value) {
    case 42L -> 1;
    default -> 0;
};
```

Jbase supports record patterns that use the component's declared primitive
type, such as `Point(int x, int y)`, and reference-type patterns on boxed
switch selectors.

## Java 25 declaration and import features

Java 25 finalized three features that affect how a host language defines its
source files, imports or constructors.

- **Module import declarations (JEP 511).** The shared Jbase import rule
  handles ordinary and static imports. A module import such as
  `import module java.base;` requires grammar and scope extensions.
  [Java 25 module import declarations](https://docs.oracle.com/en/java/javase/25/language/module-import-declarations.html)
- **Compact source files and instance main methods (JEP 512).** A host that
  wants to accept source such as `void main() { IO.println("Hello"); }` must
  define the source-file structure and entry point.
  [Java 25 compact source files and instance main methods](https://docs.oracle.com/en/java/javase/25/language/compact-source-files-instance-main-methods.html)
- **Flexible constructor bodies (JEP 513).** Statements before an explicit
  `super(...)` or `this(...)` call require host support for constructor
  declarations and early-construction rules. Jbase's local-class extension
  leaves constructor syntax to the host.
  [Java 25 flexible constructor bodies](https://docs.oracle.com/en/java/javase/25/language/flexible-constructor-bodies.html)

## Completed Java 21 audit items

Java 21 made record patterns and pattern matching for `switch` permanent.
`JbaseRecordPatternTest` also covers qualified enum `case` constants.

### [x] Qualified `this` and qualified `super`

Inside an inner class declared within `Outer`, Java permits `Outer.this.value`,
`Outer.super.field`, `Outer.super.method()`, and `Outer.super::method`.

**Implemented:** Xbase already links qualified `this` to the enclosing type, but
its ordinary feature-call compiler omitted the expression. `XJQualifiedThis`
retains the syntax after model copying; `JbaseXbaseCompiler` emits the linked type
and `.this`, and `JbaseSerializerScopeProvider` preserves both source names.
Qualified `super`
field access, invocation, and method references already compiled and executed
correctly. `JbaseLocalClassTest` checks the complete generated Java and runtime
enclosing-instance and super-dispatch behavior, plus serialization without a node
model; `AllJavaFeaturesTest` includes
qualified `this` in its compilation showcase. See
[Local classes](docs/LOCAL_CLASSES.md).

### [x] Record patterns in `instanceof` and `switch`

Assume an externally declared Java record `Point(int x, int y)`:

```java
Object value = new Point(1, 2);
if (value instanceof Point(int x, int y)) System.out.println(x + y);
int sum = switch (value) {
    case Point(var x, var y) -> x + y;
    default -> 0;
};
```

**Implemented:** Recursive record patterns support explicit and inferred `var`
components, generic records (including inference through generic interfaces), empty
records, final and mutable bindings, flow-sensitive scopes, guarded rules and colon
switch groups. Component arity, record types, primitive compatibility, unchecked
conversions, duplicate bindings, dominance and record-pattern coverage are validated.
Native Java preserves null matching, component accessor evaluation and `MatchException`
behavior. Sealed-hierarchy exhaustiveness is also implemented, as described below.
Covered by `JbaseRecordPatternTest`, `JbaseSerializerTest` and `AllJavaFeaturesTest`,
including full Java snapshots, compilation, execution and serialization without a
node model. The runtime/UI JaCoCo aggregate has 100% instruction, branch and line coverage.

### [x] Exhaustiveness over sealed hierarchies

Assume these externally declared Java types:

```java
sealed interface Shape permits Circle, Square {}
record Circle(int radius) implements Shape {}
record Square(int side) implements Shape {}
```

```java
Shape shape = new Circle(1);
int size = switch (shape) {
    case Circle c -> c.radius();
    case Square s -> s.side();
};
```

**Implemented:** Exhaustiveness follows sealed `permits` hierarchies recursively,
including nested sealed types, concrete sealed classes, generic hierarchies, and enum
leaves. Unconditional type and record patterns contribute to coverage; a literal
`true` guard is also unconditional, while other guarded patterns do not establish
coverage. Incomplete or unresolved permitted-type coverage remains non-exhaustive.
Covered by `JbaseRecordPatternTest`, `JbaseEnhancedSwitchTest`, and
`AllJavaFeaturesTest`.

### [x] Pattern switches on some boxed selector types

```java
Long value = 1L;
int result = switch (value) {
    case Long number -> number.intValue();
};
```

**Implemented:** `Long`, `Boolean`, `Float`, and `Double` remain reference selector
types during validation. Type patterns, guards, null labels, arrow rules and colon
groups compile and execute with native Java switch syntax. Primitive `long`,
`boolean`, `float`, and `double` selectors require the preview described above.
Covered by `JbaseEnhancedSwitchTest` and `AllJavaFeaturesTest`; the changed validator
method has 100% instruction, branch and line coverage.

### [x] Legal `instanceof` checks against parameterized types

```java
java.util.List<String> values = new java.util.ArrayList<String>();
if (values instanceof java.util.ArrayList<String> list) System.out.println(list);
```

**Implemented:** Checked narrowing uses the operand's static generic constraints.
Native Java preserves parameterized tests with and without bindings, generic arrays,
bounded wildcards, nested arguments and parameterized inner types. Raw operands,
unconstrained extra type parameters, incompatible arguments and unchecked narrowing
from `Object` or wildcard operands remain rejected. Regression tests compare the
complete generated Java, compile it and execute representative matches.
Covered by `JbaseInstanceOfPatternTest` and `AllJavaFeaturesTest`; the new type utility
and validator override have 100% instruction, branch and line coverage.

### [x] `assert` statements

```java
assert true;
assert true : "message";
```

**Implemented:** Assertions with optional detail expressions are parsed,
type-checked, formatted, serialized, and generated as native Java statements.
The condition must be boolean and the detail expression must not be void.
Runtime assertion status follows Java's `-ea` behavior. Covered by
`JbaseAssertStatementTest`, `JbaseFormatterTest`, `JbaseSerializerTest`, and
`AllJavaFeaturesTest`; see the [assert statement guide](docs/ASSERT_STATEMENTS.md).

### [x] Labeled statements, `break`, and `continue`

```java
exit: { break exit; }
outer: for (int i = 0; i < 2; i++) {
    for (;;) { continue outer; }
}
```

**Implemented:** Labeled statements and optional labels on `break` and `continue`
are parsed and compiled. `continue` labels must target loops, branches cannot jump
across lambda boundaries or out of switch expressions, and labeled continues preserve
updates when a basic `for` is lowered to a `while`. Covered by
`JbaseLabeledStatementTest`, `JbaseLabeledStatementCompilerTest`,
`JbaseBreakStatementDetectorTest`, `JbaseBranchingStatementDetectorTest`, and
`AllJavaFeaturesTest`; see the [labeled statements guide](docs/LABELED_STATEMENTS.md).

### [x] Multi-catch

```java
try {
    throw new java.io.IOException();
} catch (java.io.IOException | IllegalArgumentException ex) {
    ex.getMessage();
}
```

`XCatchClause` represents the alternatives with `JvmSynonymTypeReference`. The
compiler emits a type check for each alternative and resolves the catch variable
to their common supertype. Multi-catch is supported with and without
try-with-resources.

### [x] Existing-variable resources in `try`-with-resources

```java
var input = new java.io.ByteArrayInputStream(new byte[0]);
try (input) {}
```

**Implemented:** Existing final or effectively final local variables and parameters,
as well as final fields, can be used as resources when they implement
`AutoCloseable`. Existing-variable resources can be mixed with resource declarations
and retain source order. Covered by `JbaseParsingTest`, `JbaseFormatterTest`,
`JbaseVarTest`, and `JbaseCompilerTest`; see the
[try-with-resources guide](docs/TRY_WITH_RESOURCES.md).

### [x] Annotations on local variables, parameters, and type uses

```java
@A final String value = "x";
java.util.function.Consumer<String> consumer = (@A var s) -> {};
for (@A String s : new String[0]) {}
try { throw new java.io.IOException(); } catch (@A java.io.IOException ex) {}
java.util.List<@A String> values = null;
String cast = (@A String) value;
Object instance = new @A String("x");
Object array = new String @A [1];
```

Local declarations, method and lambda parameters, enhanced-for variables,
try-with-resources variables, and catch parameters retain declaration annotations.
Type-use annotations are preserved in parameterized, wildcard, array, cast,
constructor, and nested types. The annotation type must be available from the
embedding Java environment and applicable to the annotated element. Covered by
`JbaseCompilerTest`, `JbaseFormatterTest`, `JbaseSerializerTest`, and
`AllJavaFeaturesTest`; see the [annotations guide](docs/ANNOTATIONS.md).

### [x] Anonymous class creation

Solved with an extensible anonymous-class expression and an empty default body.
Jbase handles anonymous type inference (including `var` retaining added fields
and methods), constructor resolution, validation, captures, and Java generation.

Member syntax remains the responsibility of the embedding language. The test
language demonstrates nonempty bodies with its existing properties and methods:

```java
var point = new Object() {
	x: int
	y: int
	method getX(): int { return x; }
	method getY(): int { return y; }
};
point.x = 30;
point.y = 40;
System.out.println(point.getX() + ", " + point.getY());
```

See [Anonymous classes](docs/ANONYMOUS_CLASSES.md) for the grammar and inferrer
extension contract. General Java member declaration syntax remains outside Jbase.

### [x] Qualified inner-class creation

Assume an external Java class `Outer` with a public non-static member class `Inner`:

```java
Outer outer = new Outer();
Outer.Inner inner = outer.new Inner();
```

Jbase resolves the member-class constructor from the qualifier's type and emits
Java's qualified creation syntax. Ordinary constructors and qualified names of
static nested classes continue to use their existing syntax. See the
[qualified inner-class creation guide](docs/QUALIFIED_INNER_CLASS_CREATION.md).

### [x] Explicit method and constructor type arguments

```java
java.util.List<String> values = java.util.Collections.<String>emptyList();
Object value = new <String>GenericConstructor("x");
```

Method invocations and constructor invocations accept explicit executable type
arguments in Java's source positions. Constructor executable arguments remain
separate from class type arguments after the created type name, including when
both lists are present. Existing class type arguments and diamond inference are
unchanged. Explicit type arguments on method references are also supported.
Covered by parsing, serialization, formatting, compilation and the
`AllJavaFeaturesTest` showcase; see the
[explicit executable type arguments guide](docs/EXPLICIT_EXECUTABLE_TYPE_ARGUMENTS.md).

### [x] Intersection casts

```java
Object task = (Runnable & java.io.Serializable) () -> {};
```

Intersection cast types are represented with Xtext's `JvmMultiTypeReference`.
Lambda and method-reference targets use the unique functional-interface bound for
inference, while generated Java retains the complete intersection cast.

### [x] Array declarator dimensions and trailing initializer commas

Java array dimensions may follow a declarator name, and array initializers may
have a trailing comma:

```java
int values[] = {1};
int scalar = 1, more[] = {2};
java.util.function.Consumer<String[]> consumer = (String items[]) -> {};
int[] withComma = {1, 2,};
int[] constructed = new int[] {1, 2,};
```

Covered by parsing, serialization, formatting, compilation and runtime tests;
see the [array declarator guide](docs/ARRAY_DECLARATORS.md) and the
`AllJavaFeaturesTest` showcase.

### [x] Some legal assignment targets

```java
int n = 0;
(n) = 1;
java.util.List<int[]> arrays = java.util.List.of(new int[] {1});
arrays.get(0)[0] = 2;
Object array = new int[] {1};
((int[]) array)[0] = 2;
```

All these assignments are supported. The parenthesized variable target is
recorded in the AST so it also serializes without a node model. The array
assignments support method results and cast receivers. See
[assignment targets](docs/ARRAY_ASSIGNMENT_TARGETS.md).

### [x] Blank final local variables

```java
final int value;
value = 1;
System.out.println(value);
```

Blank final locals can be assigned once, including assignments in mutually
exclusive branches. Reads still require definite assignment, and repeated or
looped assignments are rejected. See the [blank final locals guide](docs/BLANK_FINAL_LOCALS.md)
and the `AllJavaFeaturesTest` showcase.

### [x] Constant-expression narrowing and narrowing followed by boxing

```java
final int ONE = 1;
byte first = ONE;
byte second = 1 + 2;
char letter = 65 + 1;
Byte boxed = 1;
```

**Implemented:** Representable constant integral expressions narrow to `byte`,
`short`, or `char` in local variable initializers and assignment right-hand sides.
Final local constants of those types or `int`, including inferred `final var`
constants, can be referenced. The same assignment contexts support narrowing
followed by boxing to `Byte`, `Short`, or `Character`. Out-of-range values and
`long` expressions are rejected; narrowing is not applied to method arguments.
Covered by `JbaseTypeComputerTest`,
`JbaseValidatorTest`, `JbaseCompilerTest`, and `AllJavaFeaturesTest`; see the
[constant-expression narrowing guide](docs/CONSTANT_EXPRESSION_NARROWING.md).

### [x] Implicit narrowing in ordinary compound assignments

```java
byte b = 1;
b += 2;
b *= 2;
b |= 2;
short s = 1;
s += 2;
char c = 65;
c += 1;
```

Java compound assignment implicitly converts the result back to the left
operand's type. Jbase supports this for ordinary narrow numeric locals as well
as its previously supported array-element and shift assignments. Regression
coverage is in `JbaseCompoundAssignmentTest`; see the
[compound assignments guide](docs/COMPOUND_ASSIGNMENTS.md).

### [x] Additional Java floating-point literal forms

```java
double hexadecimal = 0x1.8p1;
double integralSignificand = 0x1p2;
double leadingDot = .5;
double trailingDot = 1.;
double trailingDotExponent = 1.e2;
```

Jbase supports hexadecimal floating-point literals and the additional decimal
point forms shown above. Regression coverage is in `JbaseIntegerLiteralTest`;
see the [floating-point literals guide](docs/FLOATING_POINT_LITERALS.md).

### [x] Java escape sequences and Unicode lexical translation

```java
String space = "\s";
String octal = "\141";
char letter = '\141';
char unicode = '\uuuu0061';
int café = 1;
int v\u0061lue = 1;
```

**Implemented with opt in:** Java Unicode escapes can be translated once, before
tokenization, including
repeated `u` markers and escapes that introduce identifier characters or line terminators.
The parser combines non-ASCII identifier characters with adjacent ASCII identifier tokens,
and the identifier converter validates code points using Java identifier rules. Ordinary
string and character literals interpret Java's standard, `\s`, and octal escapes. Malformed
literal escapes are reported as conversion errors. Text blocks translate Unicode escapes
before their existing indentation and escape handling in either mode. The test language
opts in to whole-source translation; default DSLs keep partial reparsing.

Covered by `JbaseJavaEscapeTest`, `JbaseTextBlockTest`, and `AllJavaFeaturesTest`;
see the [Java escape sequences guide](docs/ESCAPE_SEQUENCES.md).

## Completed local class integration

### [x] Reusable local class support

Jbase supplies an extensible local-class AST base, JVM inference, lexical type
scope, capture and inheritance validation, and native Java generation. Declaration
and member syntax remain the embedding language's responsibility; Jbase itself
adds no local class syntax.

The test language and Domainmodel use `local` for named declarations, with their
existing member syntax, optional superclasses and implemented interfaces. Their
inferrers use `superClass` and `addSuperInterface` so JVM validation distinguishes
classes from interfaces. Domainmodel entities also support `implements`. For example:

```java
local Local { method value(): int { return 42; } }
Local instance = new Local();
System.out.println(instance.value());
```

Covered by `JbaseLocalClassTest`, `JbaseFormatterTest`, `AllJavaFeaturesTest` and
Domainmodel's compiler, parsing/serialization and formatter tests. See
[Local classes](docs/LOCAL_CLASSES.md) for the Domainmodel integration walkthrough
and the implementation and test class reference.

## Completed gaps from the compilation showcase

### [x] Compound assignment to array elements

```java
int[] values = {1};
values[0] += 2;
```

**Implemented:** Native Java generation supports `+=`, `-=`, `*=`, `/=`, `%=`,
`&=`, `|=`, `^=`, `<<=`, `>>=`, and `>>>=` on array elements, including
multidimensional accesses.
Receiver and index expressions are evaluated once, the element is read before the
right operand, and implicit narrowing conversions and assignment values are preserved.
Covered by `JbaseArrayCompoundAssignmentTest`, `JbaseShiftAssignmentTest`, and
`AllJavaFeaturesTest`.

### [x] Shift assignment operators

```java
int n = 8;
n <<= 1;
n >>= 1;
n >>>= 1;
```

**Implemented:** All three operators parse and compile for locals, fields, and
array elements. Native Java generation preserves single evaluation of receivers
and indexes, implicit narrowing conversions, and assignment values. Integral shift
distances include `long`; signed and unsigned right shifts retain Java semantics.

`OpMultiAssign` now matches the lexer's existing tokens, and shift/comparison
lookahead prevents higher-precedence expressions from consuming assignment prefixes.
Ordinary shifts, comparisons, and nested generic type arguments remain supported.

Covered by [JbaseShiftAssignmentTest](jbase.tests/src/jbase/tests/JbaseShiftAssignmentTest.java),
`JbaseParsingTest`, `JbaseSerializerTest`, and `AllJavaFeaturesTest`.

### [x] Binary integer literals

`int bits = 0b1010;` now compiles with value 10. Both `0b` and `0B`, `L`/`l`
suffixes, and internal underscore separators are supported.

### [x] Hexadecimal literals with a long suffix

`long mask = 0xFFL;` now compiles with value 255. Both prefix and suffix cases,
separators, and 32-bit/64-bit boundaries are covered by regression tests.
The inherited Xbase `#L` and `#BI` suffixes remain supported.

### [x] Octal integer literals change value during generation

`int octal = 077;` now generates an equivalent hexadecimal literal with value 63.
Octal `L`/`l` suffixes and separators are supported; invalid octal digits are rejected.
Floating-point literals such as `077.0` retain their decimal meaning.

[JbaseIntegerLiteralTest](jbase.tests/src/jbase/tests/JbaseIntegerLiteralTest.java)
checks generated runtime values, signed boundaries, invalid literals, and serialization
for these three features. They also appear in
[AllJavaFeaturesTest](jbase.tests/src/jbase/tests/AllJavaFeaturesTest.java).

### [x] Unary plus on a variable

```java
int n = 1;
int positive = +n;
```

Unary plus now validates and compiles with Java unary numeric promotion:
`byte`, `short`, and `char` operands promote to `int`; `int`, `long`, `float`, and
`double` retain their types. Boxed numeric operands are unboxed before promotion.
Constant narrowing for numeric literals, such as `short positive = +1;`, still works.

[JbaseNumericExtensions](jbase.lib/src/jbase/lib/JbaseNumericExtensions.java)
provides unary `operator_plus` overloads for normal operator resolution.
[JbaseUnaryPlusTest](jbase.tests/src/jbase/tests/JbaseUnaryPlusTest.java) covers
promotion, unboxing, invalid operands and narrowing, nested arithmetic, and side effects.
Variable operands also appear in
[AllJavaFeaturesTest](jbase.tests/src/jbase/tests/AllJavaFeaturesTest.java).

### [x] Multidimensional array class literals lose dimensions

```java
Class<?> primitiveType = int[][].class;
Class<?> referenceType = String[][][].class;
```

**Implemented:** Every dimension is preserved in type computation, generated Java,
and annotation values. Primitive array literals have primitive component types:
`int[][].class` has type `Class<int[][]>`, while `int.class` retains `Class<Integer>`.

The `XJClassObject.arrayDimensions` model attribute now retains duplicate `[]`
values instead of collapsing them into one dimension.
[JbaseArrayClassLiteralTest](jbase.tests/src/jbase/tests/JbaseArrayClassLiteralTest.java)
covers model dimensions, primitive and reference types, generated Java, runtime
class objects, annotations, and serialization of parsed and edited dimensions.
Both multidimensional examples also appear in `AllJavaFeaturesTest`.

## Historical preview features

### String templates

String templates (JEPs 430 and 459) were previewed in Java 21 and 22 and
withdrawn before Java 23. See Oracle's
[Java language changes by release](https://docs.oracle.com/en/java/javase/25/language/java-language-changes-release.html).

```java
String value = STR."answer \{1 + 2}";
```

Jbase rejects the former processor/template syntax. Ordinary strings and text
blocks are supported.
