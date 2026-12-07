package jbase.tests;

import static org.junit.Assert.assertTrue;

import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.diagnostics.Severity;
import org.eclipse.xtext.serializer.ISerializer;
import org.eclipse.xtext.testing.InjectWith;
import org.eclipse.xtext.testing.XtextRunner;
import org.eclipse.xtext.testing.util.ParseHelper;
import org.junit.Test;
import org.junit.runner.RunWith;

import com.google.inject.Inject;

import jbase.tests.util.Java25JbaseTestlanguageInjectorProvider;

@RunWith(XtextRunner.class)
@InjectWith(Java25JbaseTestlanguageInjectorProvider.class)
public class JbaseUnnamedVariablesTest extends JbaseAbstractCompilerTest {
	private static final String PATTERNS = """
		import jbase.testlanguage.tests.RecordPatternTypes.Point;
		import jbase.testlanguage.tests.RecordPatternTypes.Box;
		import jbase.testlanguage.tests.SealedTypes.Shape;
		import jbase.testlanguage.tests.SealedTypes.Circle;
		import jbase.testlanguage.tests.SealedTypes.Square;
		method testMe() {
			Object value = new Point(1, 2);
			if (value instanceof Point(int x, _)) System.out.println(x);
			if (value instanceof String _ && value instanceof String _) {}
			if (value instanceof Point(int _, var _) && value instanceof Point(_, _)) {
				System.out.println(new Box<String>(null) instanceof Box(_));
			}
			int kind = switch (value) {
				case String _, Integer _ when value != null -> 1;
				case Box(_), Point(int _, _) -> 2;
				default -> 0;
			};
			System.out.println(kind);
			switch (value) {
				case String _, Point(_, _): System.out.println("matched"); break;
				default: break;
			}
		}
		method classify(Shape value) : int {
			return switch (value) {
				case Circle _, Square _ -> 1;
			};
		}
		method pointValue(Point value) : int {
			return switch (value) {
				case Point(_, _) -> 1;
			};
		}
		""";

	@Inject
	private ParseHelper<EObject> parser;

	@Inject
	private ISerializer serializer;

	@Test
	public void unnamedDeclarationsPreserveEvaluation() throws Exception {
		final var source = """
			import java.util.function.IntBinaryOperator;
			import java.util.function.IntUnaryOperator;
			method testMe() {
				int[] count = new int[] {0};
				int _ = ++count[0], _ = ++count[0];
				final var _ = ++count[0];
				for (int _ = ++count[0], _ = ++count[0], i = 0; i < 1; i++) {}
				for (var _ : new int[] {1, 2}) count[0]++;
				try (AutoCloseable _ = () -> { count[0]++; };
						var _ = (AutoCloseable) () -> { count[0]++; }) {
					throw new IllegalArgumentException();
				} catch (IllegalArgumentException | IllegalStateException _) {
					count[0]++;
				}
				IntBinaryOperator inferred = (_, _) -> 1;
				IntBinaryOperator typed = (int _, int _) -> 2;
				IntBinaryOperator withVar = (var _, var n) -> n;
				IntUnaryOperator single = _ -> 4;
				System.out.println(count[0] + inferred.applyAsInt(0, 0)
					+ typed.applyAsInt(0, 0) + withVar.applyAsInt(0, 3) + single.applyAsInt(0));
			}
			""";
		compilationTestHelper.compile(source, result -> {
			assertNoValidationErrors(result);
			assertContains(result.getSingleGeneratedCode(), "int _ =", "final var _ =",
				"for (var _ :", "AutoCloseable _ =", "(int _,int _) ->");
			assertGeneratedJavaCodeCompiles(result);
		});
		assertExecuteMain(source, "20\n");
	}

	@Test
	public void unnamedPatternsAndSwitchAlternatives() throws Exception {
		compilationTestHelper.compile(PATTERNS, result -> {
			assertNoValidationErrors(result);
			assertContains(result.getSingleGeneratedCode(), "instanceof RecordPatternTypes.Point(int x, _)",
				"case String _, Integer _ when ", "case RecordPatternTypes.Box(_), RecordPatternTypes.Point(int _, _) ->",
				"case String _, RecordPatternTypes.Point(_, _):",
				"case SealedTypes.Circle _, SealedTypes.Square _ ->");
			assertGeneratedJavaCodeCompiles(result);
		});
		assertExecuteMain(PATTERNS, "1\ntrue\n2\nmatched\n");
	}

	@Test
	public void unnamedFormsRoundTripWithAndWithoutNodes() throws Exception {
		final var source = PATTERNS + "int _ = 1, _ = 2;\n"
			+ "java.util.function.IntBinaryOperator f = (_, _) -> 1;";
		final var parsed = parser.parse(source);
		assertRoundTrip(parsed);
		// Copied models have no nodes to preserve import semicolons or static qualifiers.
		final var withoutImports = parser.parse("""
			Object value = null;
			int n = 0;
			if (value instanceof jbase.testlanguage.tests.RecordPatternTypes.Point(int x, _)) n = x;
			switch (value) {
				case String _, Integer _: n = 1; break;
				default: break;
			}
			int _ = n, _ = 2;
			java.util.function.IntBinaryOperator f = (_, _) -> 1;
			""");
		EcoreUtil.resolveAll(withoutImports);
		final var copy = EcoreUtil.copy(withoutImports);
		final var resource = withoutImports.eResource();
		resource.getContents().clear();
		resource.getContents().add(copy);
		assertRoundTrip(copy);
	}

	private void assertRoundTrip(final EObject model) throws Exception {
		final var serialized = serializer.serialize(model);
		assertContains(serialized.replaceAll("\\s+", ""), "Point(intx,_)", "Integer_", "(_,_)");
		final var reparsed = parser.parse(serialized);
		assertTrue(serialized + "\n" + reparsed.eResource().getErrors(),
			reparsed.eResource().getErrors().isEmpty());
		checkCompilation(serialized, null);
	}

	@Test
	public void invalidUnderscoreUses() throws Exception {
		assertError("int _;", "requires an initializer");
		assertError("int n = 0, _;", "requires an initializer");
		assertError("for (int _; ; ) break;", "requires an initializer");
		assertError("try (AutoCloseable _ = ) {}", "resource declaration requires an initializer");
		for (final var source : new String[] {
			"int _ = 1; System.out.println(_);",
			"int _ = 1; _ = 2;",
			"int _[] = new int[1];",
			"int _ = 1; System.out.println(^_);",
			"int ^_ = 1;",
			"method f(int _) {}",
			"Object o = null; boolean b = o instanceof _;",
			"Object o = null; switch (o) { case _ -> {} default -> {} }",
			"Object o = null; switch (o) { case String _, null -> {} default -> {} }"
		}) {
			assertError(source, "");
		}
		checkCompilation("int _value = 1; int __ = _value; System.out.println(__);", null);
	}

	@Test
	public void invalidSwitchAlternatives() throws Exception {
		final var prefix = "Object value = null; switch (value) { ";
		assertError(prefix + "case String named, Integer _ -> {} default -> {} }",
			"cannot declare a named pattern variable");
		assertError(prefix + "case String _, Integer named -> {} default -> {} }",
			"cannot declare a named pattern variable");
		assertError("import jbase.testlanguage.tests.RecordPatternTypes.Point;\n" + prefix
			+ "case String _, Point(int _, int y) -> {} default -> {} }",
			"cannot declare a named pattern variable");
		final var pointImport = "import jbase.testlanguage.tests.RecordPatternTypes.Point;\n";
		assertError(pointImport + prefix + "case String _, final Point(_, _) -> {} default -> {} }",
			"A record pattern cannot be final");
		assertError(pointImport + prefix + "case Point(_, _), Point(int _, _) -> {} default -> {} }",
			"dominated");
		assertError(prefix + "case Number _, Integer _ -> {} default -> {} }", "dominated");
		assertError(prefix + "case String _, Number _ -> {} case Integer _ -> {} default -> {} }",
			"dominated");
		assertError(prefix + "case String _, int _ -> {} default -> {} }", "Primitives");
		assertError("String value = null; switch (value) { case String _, Integer _ -> {} }", "Cannot cast");
	}

	private void assertError(final String source, final String message) throws Exception {
		final var issues = validationTestHelper.validate(parser.parse(source));
		assertTrue(source + "\n" + issues, issues.stream().anyMatch(issue ->
			issue.getSeverity() == Severity.ERROR && issue.getMessage().contains(message)));
	}

	private void assertContains(final String actual, final String... expected) {
		for (final var text : expected) {
			assertTrue("Expected " + text + " in:\n" + actual, actual.contains(text));
		}
	}
}
