/**
 * 
 */
package jbase.compiler;

import java.util.HashSet;
import java.util.Set;

import org.eclipse.emf.common.util.EList;
import org.eclipse.emf.ecore.EStructuralFeature;
import org.eclipse.emf.ecore.util.EcoreUtil;
import org.eclipse.xtext.EcoreUtil2;
import org.eclipse.xtext.common.types.JvmField;
import org.eclipse.xtext.common.types.JvmFormalParameter;
import org.eclipse.xtext.common.types.JvmIdentifiableElement;
import org.eclipse.xtext.common.types.JvmMultiTypeReference;
import org.eclipse.xtext.common.types.JvmOperation;
import org.eclipse.xtext.common.types.JvmSynonymTypeReference;
import org.eclipse.xtext.common.types.JvmType;
import org.eclipse.xtext.common.types.JvmTypeReference;
import org.eclipse.xtext.common.types.TypesPackage;
import org.eclipse.xtext.generator.trace.ILocationData;
import org.eclipse.xtext.nodemodel.util.NodeModelUtils;
import org.eclipse.xtext.util.Strings;
import org.eclipse.xtext.util.Tuples;
import org.eclipse.xtext.xbase.XAbstractFeatureCall;
import org.eclipse.xtext.xbase.XAbstractWhileExpression;
import org.eclipse.xtext.xbase.XAssignment;
import org.eclipse.xtext.xbase.XBasicForLoopExpression;
import org.eclipse.xtext.xbase.XBinaryOperation;
import org.eclipse.xtext.xbase.XBlockExpression;
import org.eclipse.xtext.xbase.XCasePart;
import org.eclipse.xtext.xbase.XCastedExpression;
import org.eclipse.xtext.xbase.XCatchClause;
import org.eclipse.xtext.xbase.XClosure;
import org.eclipse.xtext.xbase.XConstructorCall;
import org.eclipse.xtext.xbase.XExpression;
import org.eclipse.xtext.xbase.XFeatureCall;
import org.eclipse.xtext.xbase.XForLoopExpression;
import org.eclipse.xtext.xbase.XIfExpression;
import org.eclipse.xtext.xbase.XNumberLiteral;
import org.eclipse.xtext.xbase.XStringLiteral;
import org.eclipse.xtext.xbase.XSwitchExpression;
import org.eclipse.xtext.xbase.XThrowExpression;
import org.eclipse.xtext.xbase.XTryCatchFinallyExpression;
import org.eclipse.xtext.xbase.XUnaryOperation;
import org.eclipse.xtext.xbase.XVariableDeclaration;
import org.eclipse.xtext.xbase.XbasePackage;
import org.eclipse.xtext.xbase.annotations.xAnnotations.XAnnotation;
import org.eclipse.xtext.xbase.compiler.FeatureCallCompiler;
import org.eclipse.xtext.xbase.compiler.XbaseCompiler;
import org.eclipse.xtext.xbase.compiler.output.ITreeAppendable;
import org.eclipse.xtext.xbase.lib.IterableExtensions;
import org.eclipse.xtext.xbase.typesystem.references.LightweightTypeReference;
import org.eclipse.xtext.xbase.util.XbaseUsageCrossReferencer;

import com.google.common.base.Joiner;
import com.google.inject.Inject;

import jbase.controlflow.JbaseBranchingStatementDetector;
import jbase.conversion.JbaseTextBlockValueConverter;
import jbase.jbase.XJAdditionalXVariableDeclaration;
import jbase.jbase.XJAnonymousClass;
import jbase.jbase.XJAnonymousClassBody;
import jbase.jbase.XJArrayAccess;
import jbase.jbase.XJArrayAccessExpression;
import jbase.jbase.XJAssignment;
import jbase.jbase.XJArrayConstructorCall;
import jbase.jbase.XJArrayLiteral;
import jbase.jbase.XJAssertStatement;
import jbase.jbase.XJBranchingStatement;
import jbase.jbase.XJBreakStatement;
import jbase.jbase.XJCasePart;
import jbase.jbase.XJCharLiteral;
import jbase.jbase.XJClassObject;
import jbase.jbase.XJComponentPattern;
import jbase.jbase.XJConditionalExpression;
import jbase.jbase.XJConstructorCall;
import jbase.jbase.XJContinueStatement;
import jbase.jbase.XJInstanceOfExpression;
import jbase.jbase.XJJvmFormalParameter;
import jbase.jbase.XJLabeledStatement;
import jbase.jbase.XJLocalClass;
import jbase.jbase.XJMethodReference;
import jbase.jbase.XJPrefixOperation;
import jbase.jbase.XJQualifiedThis;
import jbase.jbase.XJRecordPattern;
import jbase.jbase.XJSemicolonStatement;
import jbase.jbase.XJSwitchExpression;
import jbase.jbase.XJTryWithResourcesExistingResource;
import jbase.jbase.XJTryWithResourcesStatement;
import jbase.jbase.XJTryWithResourcesVariableDeclaration;
import jbase.jbase.XJVariableDeclaration;
import jbase.jbase.XJYieldStatement;
import jbase.jvmmodel.JbaseAnonymousClassUtil;
import jbase.scoping.featurecalls.JbaseOperatorMapping;
import jbase.typesystem.JbasePatternVariables;
import jbase.util.JbaseExpressionHelper;
import jbase.util.JbaseExpressionHelper.BaseCase;
import jbase.util.JbaseExpressionHelper.StepCase;
import jbase.util.JbaseModelUtil;
import jbase.util.JbaseSwitches;
import jbase.util.JbaseSwitches.CasePattern;

/**
 * Generates Java expressions and statements while retaining Xbase's ordinary lambda compiler.
 * Method references are intercepted before inherited XClosure dispatch and emitted with
 * native Java reference syntax. Lambda-related customizations preserve blank local
 * declarations and the control-flow boundaries of loops inside closures.
 * Type patterns retain native instanceof syntax and their boolean flow scopes.
 *
 * @author Lorenzo Bettini
 */
public class JbaseXbaseCompiler extends XbaseCompiler {
	@Inject
	private JbaseAnonymousClassUtil anonymousTypes;
	
	private static final String INSTANCEOF_OPERATOR = " instanceof ";

	private static final String FINAL_MODIFIER = "final ";
	private static final String ASSIGNED_TRUE = " = true;";

	@Inject
	private JbaseModelUtil modelUtil;

	@Inject
	private JbaseBranchingStatementDetector branchingStatementDetector;

	@Inject
	private JbaseExpressionHelper expressionHelper;

	@Inject
	private JbaseTextBlockValueConverter textBlockValueConverter;

	@Override
	public ITreeAppendable compile(final XExpression expression, final ITreeAppendable appendable,
			final LightweightTypeReference returnType, final Set<JvmTypeReference> exceptions) {
		// Reserve binding names before any synthetic locals are allocated. Java permits
		// disjoint patterns with the same spelling, so emit each binding's original name.
		for (final var pattern : EcoreUtil2.getAllContentsOfType(
				expression, XJInstanceOfExpression.class)) {
			final var variable = pattern.getPatternVariable();
			if (JbasePatternVariables.isNamed(variable) && !appendable.hasObject(variable.getName())) {
				appendable.declareVariable(variable, variable.getName());
			}
		}
		for (final var part : EcoreUtil2.getAllContentsOfType(expression, XJCasePart.class)) {
			final var variable = part.getPatternVariable();
			if (JbasePatternVariables.isNamed(variable) && !appendable.hasObject(variable.getName())) {
				appendable.declareVariable(variable, variable.getName());
			}
		}
		for (final var component : EcoreUtil2.getAllContentsOfType(expression, XJComponentPattern.class)) {
			if (JbasePatternVariables.isNamed(component) && !appendable.hasObject(component.getName())) {
				appendable.declareVariable(component, component.getName());
			}
		}
		return super.compile(expression, appendable, returnType, exceptions);
	}

	@Override
	protected void _toJavaExpression(final XCastedExpression expression,
			final ITreeAppendable appendable) {
		if (expression.getType() instanceof JvmMultiTypeReference
				&& expression.getTarget() instanceof XClosure) {
			appendable.append("((");
			serialize(expression.getType(), expression, appendable);
			appendable.append(") ");
			if (expression.getTarget() instanceof XJMethodReference) {
				internalToConvertedExpression(expression.getTarget(), appendable);
			} else {
				final var closure = (XClosure) expression.getTarget();
				final var type = getLightweightType(closure);
				final var operation = java.util.Objects.requireNonNull(
					findImplementingOperation(type),
					"Intersection cast closure has no functional-interface target");
				toLambda(closure, appendable.trace(closure, false), type, operation, false);
			}
			appendable.append(")");
		} else {
			super._toJavaExpression(expression, appendable);
		}
	}

	@Override
	protected void _toJavaStatement(final XCastedExpression expression,
			final ITreeAppendable appendable, final boolean isReferenced) {
		if (expression.getType() instanceof JvmMultiTypeReference
				&& expression.getTarget() instanceof XClosure) {
			return;
		}
		super._toJavaStatement(expression, appendable, isReferenced);
	}

	@Override
	protected String getReferenceName(final XExpression expression,
			final ITreeAppendable appendable) {
		if (expression instanceof XFeatureCall call
				&& (call.getFeature().eContainer() instanceof XJCasePart
					|| call.getFeature() instanceof XJComponentPattern)) {
			return call.getFeature().getSimpleName();
		}
		return super.getReferenceName(expression, appendable);
	}

	/**
	 * Prepares reference receivers as ordinary expressions instead of compiling a closure body.
	 * Typed qualifiers have no receiver expression to prepare. The corresponding expression
	 * hook emits the reference itself, including its creation-time receiver evaluation.
	 */
	@Override
	protected void doInternalToJavaStatement(final XExpression obj,
			final ITreeAppendable appendable, final boolean isReferenced) {
		switch (obj) {
			case XJLocalClass declaration -> {
				classBodyAppendable(appendable).generateLocalClass(declaration);
			}
			case XJAnonymousClass anonymous -> {
				internalToJavaStatement(anonymous.getConstructorCall(), appendable, isReferenced);
			}
			case XJArrayConstructorCall call -> { /* compile only as expression */ }
			case XJArrayAccessExpression access -> { /* compile only as expression */ }
			case XJClassObject classObject -> { /* compile only as expression */ }
			case XBinaryOperation operation when isNativeCompoundAssignment(operation) -> {
				// Keep the element read/checks ahead of the RHS, with no operand hoisting.
				if (!isReferenced) {
					appendable.newLine();
					featureCalltoJavaExpression(operation, appendable, false);
					appendable.append(";");
				}
			}
			case XJMethodReference reference -> {
				if (reference.getReceiver() != null) {
					internalToJavaStatement(reference.getReceiver(), appendable, true);
				}
			}
			case XJYieldStatement statement -> {
				if (!canCompileToJavaExpression(statement.getExpression(), appendable)) {
					internalToJavaStatement(statement.getExpression(), appendable, true);
				}
				appendable.newLine().append("yield ");
				internalToJavaExpression(statement.getExpression(), appendable);
				appendable.append(";");
			}
			case XJContinueStatement statement -> compileContinueStatement(statement, appendable);
			case XJBreakStatement statement ->
				compileBranchingStatement(statement, appendable, "break");
			case XJLabeledStatement statement -> compileLabeledStatement(statement, appendable,
				isReferenced);
			case XJAssertStatement statement -> compileAssertStatement(statement, appendable);
			case XJSemicolonStatement statement ->
				compileSemicolonStatement(statement, appendable, isReferenced);
			case null, default -> super.doInternalToJavaStatement(obj, appendable, isReferenced);
		}
	}

	/**
	 * Emits updates needed when a basic for has been transformed to a while loop.
	 * A continue in a lambda's own loop must not update an enclosing basic for: the nearest
	 * while/enhanced-for containment checks discard that unrelated outer loop first.
	 */
	private void compileContinueStatement(XJContinueStatement st, ITreeAppendable b) {
		XBasicForLoopExpression basicForLoop = getContinueTarget(st);
		if (st.getLabel() == null && basicForLoop != null
				&& (EcoreUtil.isAncestor(basicForLoop,
					EcoreUtil2.getContainerOfType(st, XAbstractWhileExpression.class))
				|| EcoreUtil.isAncestor(basicForLoop,
					EcoreUtil2.getContainerOfType(st, XForLoopExpression.class)))) {
			// Only the loop targeted by continue may contribute update expressions.
			// In particular, a lambda's own loop must not update an enclosing for.
			basicForLoop = null;
		}
		
		if (basicForLoop != null && !canCompileToJavaBasicForStatement(basicForLoop, b)) {
			// the for loop is translated into a while statement, so, before
			// the continue; we must perform the update expressions and then
			// check the while condition.
			
			EList<XExpression> updateExpressions = basicForLoop.getUpdateExpressions();
			for (XExpression updateExpression : updateExpressions) {
				internalToJavaStatement(updateExpression, b, false);
			}
			
			final String varName = b.getName(basicForLoop);
			
			XExpression expression = basicForLoop.getExpression();
			if (expression != null) {
				internalToJavaStatement(expression, b, true);
				b.newLine().append(varName).append(" = ");
				internalToJavaExpression(expression, b);
				b.append(";");
			} else {
				b.newLine().append(varName).append(ASSIGNED_TRUE);
			}
		}
		compileBranchingStatement(st, b, "continue");
	}

	/**
	 * Finds the basic {@code for} loop whose updates must run before a lowered-loop continue.
	 * An explicit label targets only the loop directly wrapped by that label; lookup stops at
	 * lambda and anonymous-class boundaries because branches cannot cross them.
	 *
	 * @param statement the continue statement to resolve
	 * @return its basic-for target, or {@code null} when it targets another construct
	 */
	protected XBasicForLoopExpression getContinueTarget(final XJContinueStatement statement) {
		if (statement.getLabel() == null) {
			return EcoreUtil2.getContainerOfType(statement, XBasicForLoopExpression.class);
		}
		for (var parent = statement.eContainer(); parent != null; parent = parent.eContainer()) {
			if (parent instanceof XJLabeledStatement labeled
					&& statement.getLabel().equals(labeled.getName())) {
				return labeled.getStatement() instanceof XBasicForLoopExpression loop ? loop : null;
			}
			if (parent instanceof XClosure || parent instanceof XJAnonymousClassBody) {
				return null;
			}
		}
		return null;
	}

	/**
	 * Emits a label on its statement, except when a basic {@code for} is lowered; in that case
	 * the label is emitted on the generated {@code while} so labeled continues still target it.
	 *
	 * @param statement the labeled statement to compile
	 * @param appendable the output receiving generated Java
	 * @param isReferenced whether the statement's value is used
	 */
	private void compileLabeledStatement(final XJLabeledStatement statement,
			final ITreeAppendable appendable, final boolean isReferenced) {
		if (statement.getStatement() instanceof XBasicForLoopExpression loop
				&& !canCompileToJavaBasicForStatement(loop, appendable)) {
			internalToJavaStatement(statement.getStatement(), appendable, isReferenced);
			return;
		}
		appendable.newLine().append(statement.getName()).append(":");
		internalToJavaStatement(statement.getStatement(), appendable, isReferenced);
	}

	private void compileClassObject(XJClassObject e, ITreeAppendable b) {
		XAbstractFeatureCall featureCall = (XAbstractFeatureCall) e.getTypeExpression();
		// we must append it as a JvmType so that the corresponding import statement
		// is generated in the Java code
		b.append((JvmType) featureCall.getFeature()).
			append(Joiner.on("").join(e.getArrayDimensions())).append(".class");
	}

	/**
	 * Emits a labeled or unlabeled {@code break} or {@code continue} statement.
	 *
	 * @param statement the branching statement to compile
	 * @param appendable the output receiving generated Java
	 * @param instruction either {@code break} or {@code continue}
	 */
	private void compileBranchingStatement(final XJBranchingStatement statement,
			final ITreeAppendable appendable, final String instruction) {
		appendable.newLine().append(instruction);
		if (statement.getLabel() != null) {
			appendable.append(" ").append(statement.getLabel());
		}
		appendable.append(";");
	}

	private void compileAssertStatement(final XJAssertStatement statement,
			final ITreeAppendable appendable) {
		appendable.newLine().append("assert ");
		internalToJavaExpression(statement.getCondition(), appendable);
		if (statement.getMessage() != null) {
			appendable.append(" : ");
			internalToJavaExpression(statement.getMessage(), appendable);
		}
		appendable.append(";");
	}

	private void compileSemicolonStatement(XJSemicolonStatement st, ITreeAppendable b,
			boolean isReferenced) {
		XExpression expression = st.getExpression();
		if (expression != null) {
			doInternalToJavaStatement(expression, b, isReferenced);
		} else {
			b.append(";");
		}
	}

	@Override
	protected void internalToConvertedExpression(final XExpression expression,
			final ITreeAppendable appendable, final LightweightTypeReference expected) {
		if (isNarrowingThenBoxing(expression, expected)) {
			internalToConvertedExpression(expression, appendable.trace(expression, true));
		} else if (expression instanceof XSwitchExpression) {
			// Java switch expressions are poly expressions. Their yields already carry
			// the target conversion; converting the switch again can unbox twice.
			internalToConvertedExpression(expression, appendable.trace(expression, true));
		} else {
			super.internalToConvertedExpression(expression, appendable, expected);
		}
	}

	private boolean isNarrowingThenBoxing(final XExpression expression,
			final LightweightTypeReference expected) {
		return expected != null && expected.isWrapper()
			&& isConstantNarrowingAssignment(expression, expected);
	}

	private boolean isConstantNarrowingAssignment(final XExpression expression,
			final LightweightTypeReference expected) {
		if (expected == null || !isAssignmentConversionContext(expression)) {
			return false;
		}
		final var narrowedType = expected.isWrapper()
			? expected.getPrimitiveIfWrapperType() : expected;
		if (!Set.of("byte", "short", "char").contains(narrowedType.getIdentifier())) {
			return false;
		}
		return "int".equals(getLightweightType(expression).getIdentifier());
	}

	private boolean isAssignmentConversionContext(final XExpression expression) {
		return expression.eContainer() instanceof XVariableDeclaration
			|| expression.eContainer() instanceof XAssignment;
	}

	private LightweightTypeReference getAssignmentTargetType(final XExpression expression) {
		if (expression.eContainer() instanceof XVariableDeclaration declaration) {
			return getLightweightType((JvmIdentifiableElement) declaration);
		}
		if (expression.eContainer() instanceof XAssignment assignment) {
			return getLightweightType(assignment.getFeature());
		}
		return null;
	}

	@Override
	protected void internalToConvertedExpression(final XExpression obj,
			final ITreeAppendable appendable) {
		switch (obj) {
			case XJQualifiedThis call ->
				compileQualifiedThis(call, appendable);
			case XJAnonymousClass anonymous ->
				internalToJavaExpression(anonymous.getConstructorCall(), appendable);
			case XJArrayConstructorCall call -> compileJavaExpression(call, appendable);
			case XJArrayAccessExpression access -> compileJavaExpression(access, appendable);
			case XJCharLiteral literal -> compileJavaExpression(literal, appendable);
			case XStringLiteral literal -> compileStringLiteral(literal, appendable);
			case XJClassObject classObject -> compileClassObject(classObject, appendable);
			case XSwitchExpression expression ->
				compileEnhancedSwitch(expression, appendable);
			case XJMethodReference reference -> compileReference(reference, appendable);
			case XJInstanceOfExpression pattern -> compilePattern(pattern, appendable);
			case XJConditionalExpression conditional when needsNativeConditional(conditional) ->
				compileNativeConditional(conditional, appendable);
			case null, default -> super.internalToConvertedExpression(obj, appendable);
		}
	}

	/**
	 * Xbase links {@code Outer.this} to the enclosing type, but its feature-call
	 * compiler drops the receiver. The dedicated model subtype retains this syntax
	 * even after copying or serializing the model.
	 */
	private void compileQualifiedThis(final XJQualifiedThis call,
			final ITreeAppendable appendable) {
		appendable.append((JvmType) call.getFeature()).append(".this");
	}

	/**
	 * Compiles anonymous creation expressions with their inferred body.
	 *
	 * <p>Unlike an ordinary constructor call, an anonymous-class call must emit the
	 * generated members after the constructor arguments.
	 */
	@Override
	protected void constructorCallToJavaExpression(final XConstructorCall call,
			final ITreeAppendable appendable) {
		final var jbaseCall = (XJConstructorCall) call;
		if (jbaseCall.getQualifier() != null) {
			compileQualifiedConstructorCall(jbaseCall, appendable);
			return;
		}
		if (!(call.eContainer() instanceof XJAnonymousClass anonymous)) {
			super.constructorCallToJavaExpression(call, appendable);
			return;
		}
		compileAnonymousConstructorCall(call, anonymous, appendable);
	}

	/**
	 * Emits the source constructor call followed by the anonymous class body.
	 *
	 * <p>Xbase's normal constructor-call compiler emits only object creation; Jbase must also
	 * generate the inferred members inside Java's anonymous-class body syntax.
	 */
	private void compileAnonymousConstructorCall(final XConstructorCall call,
			final XJAnonymousClass anonymous, final ITreeAppendable appendable) {
		appendable.append("new ");
		appendExplicitConstructorTypeArguments((XJConstructorCall) call, appendable);
		appendable.append(anonymousTypes.getSuperType(anonymous));
		appendExplicitTypeArguments(anonymous, appendable);
		appendConstructorArguments(call, appendable);
		final var type = call.getConstructor().getDeclaringType();
		classBodyAppendable(appendable).generateAnonymousClassBody(anonymous, type);
	}

	/** Requires the appendable supplied by the Jbase generator for class emission. */
	private JbaseClassAwareTreeAppendable classBodyAppendable(
			final ITreeAppendable appendable) {
		if (appendable instanceof JbaseClassAwareTreeAppendable classAppendable) {
			return classAppendable;
		}
		throw new IllegalStateException(
			"Jbase class generation requires a JbaseClassAwareTreeAppendable");
	}

	private void compileQualifiedConstructorCall(final XJConstructorCall call,
			final ITreeAppendable appendable) {
		internalToJavaExpression(call.getQualifier(), appendable);
		appendable.append(".new ");
		appendExplicitConstructorTypeArguments(call, appendable);
		appendSourceAnnotations(call.getSourceAnnotations(), appendable);
		appendable.append(call.getConstructor().getDeclaringType().getSimpleName());
		appendExplicitTypeArguments(call, appendable);
		appendConstructorArguments(call, appendable);
	}

	private void appendExplicitTypeArguments(final XJAnonymousClass anonymous,
			final ITreeAppendable appendable) {
		appendExplicitTypeArguments(anonymous.getConstructorCall(), appendable);
	}

	private void appendExplicitTypeArguments(final XJConstructorCall creation,
			final ITreeAppendable appendable) {
		if (!creation.isExplicitTypeArguments()) {
			return;
		}
		appendable.append("<");
		for (var i = 0; i < creation.getTypeArguments().size(); i++) {
			if (i != 0) {
				appendable.append(", ");
			}
			getTypeReferenceSerializer().serialize(creation.getTypeArguments().get(i),
				creation, appendable);
		}
		appendable.append(">");
	}

	private void appendExplicitConstructorTypeArguments(final XJConstructorCall creation,
			final ITreeAppendable appendable) {
		if (creation.getConstructorTypeArguments().isEmpty()) {
			return;
		}
		appendable.append("<");
		for (var i = 0; i < creation.getConstructorTypeArguments().size(); i++) {
			if (i != 0) {
				appendable.append(", ");
			}
			getTypeReferenceSerializer().serialize(creation.getConstructorTypeArguments().get(i),
				creation, appendable);
		}
		appendable.append(">");
	}

	private void appendConstructorArguments(final XConstructorCall call,
			final ITreeAppendable appendable) {
		appendable.append("(");
		for (var i = 0; i < call.getArguments().size(); i++) {
			if (i != 0) {
				appendable.append(", ");
			}
			internalToJavaExpression(call.getArguments().get(i), appendable);
		}
		appendable.append(")");
	}

	private void compileStringLiteral(final XStringLiteral literal,
			final ITreeAppendable appendable) {
		final var nodes = NodeModelUtils.findNodesForFeature(literal,
				XbasePackage.Literals.XSTRING_LITERAL__VALUE);
		if (!nodes.isEmpty() && nodes.getFirst().getText().startsWith("\"\"\"")) {
			var content = textBlockValueConverter.normalizedContent(nodes.getFirst().getText());
			if (!content.translateEscapes().equals(literal.getValue())) {
				// A model transformation may have changed the value without changing its node.
				content = textBlockValueConverter.normalizedContent(
						textBlockValueConverter.toString(literal.getValue()));
			}
			// TreeAppendable adds the current Java indentation after every newline.
			appendable.append("\"\"\"\n").append(content).append("\"\"\"");
		} else {
			super.internalToConvertedExpression(literal, appendable);
		}
	}

	/**
	 * Emits native Java reference syntax without lowering it to a lambda invocation.
	 * Lowering {@code receiver()::method} could defer evaluation or a null check, and
	 * lowering {@code super::method} could change dispatch. Type literal qualifiers are
	 * appended as JvmType values (not as Class<T> expressions) to retain import management;
	 * parameterized/array qualifiers and explicit executable arguments use the type serializer.
	 */
	private void compileReference(final XJMethodReference reference,
			final ITreeAppendable appendable) {
		if (reference.getType() != null) {
			getTypeReferenceSerializer().serialize(reference.getType(), reference, appendable);
		} else if (reference.getReceiver() instanceof XAbstractFeatureCall call
				&& call.isTypeLiteral()) {
			appendable.append((JvmType) call.getFeature());
		} else {
			internalToJavaExpression(reference.getReceiver(), appendable);
		}
		appendable.append("::");
		if (!reference.getTypeArguments().isEmpty()) {
			appendable.append("<");
			for (var i = 0; i < reference.getTypeArguments().size(); i++) {
				if (i != 0) {
					appendable.append(", ");
				}
				getTypeReferenceSerializer().serialize(
					reference.getTypeArguments().get(i), reference, appendable);
			}
			appendable.append(">");
		}
		appendable.append(reference.getMember());
	}

	private void compilePattern(final XJInstanceOfExpression pattern,
			final ITreeAppendable appendable) {
		if (pattern.getPatternVariable() != null || pattern.getRecordPattern() != null) {
			appendable.append("(");
			internalToJavaExpression(pattern.getExpression(), appendable);
			appendable.append(INSTANCEOF_OPERATOR);
			if (pattern.isFinal()) {
				appendable.append(FINAL_MODIFIER);
			}
			getTypeReferenceSerializer().serialize(pattern.getType(), pattern, appendable);
			if (pattern.getRecordPattern() != null) {
				compileRecordPattern(pattern.getRecordPattern(), appendable);
			} else {
				// Java permits the same name in disjoint flow scopes; do not rename it.
				appendable.append(" ").append(pattern.getPatternVariable().getName());
			}
			appendable.append(")");
		} else {
			super._toJavaExpression(pattern, appendable);
		}
	}

	private void compileRecordPattern(final XJRecordPattern pattern, final ITreeAppendable appendable) {
		appendable.append("(");
		var separator = "";
		for (final var component : pattern.getComponents()) {
			appendable.append(separator);
			separator = ", ";
			if (component.isMatchAll()) {
				appendable.append("_");
				continue;
			}
			if (component.isFinal()) {
				appendable.append(FINAL_MODIFIER);
			}
			if (component.isInferred()) {
				appendable.append("var");
			} else {
				getTypeReferenceSerializer().serialize(component.getParameterType(), component, appendable);
			}
			if (component.getRecordPattern() != null) {
				compileRecordPattern(component.getRecordPattern(), appendable);
			} else {
				appendable.append(" ").append(component.getName());
			}
		}
		appendable.append(")");
	}

	private boolean containsPattern(final XExpression expression) {
		return expression != null && (expression instanceof XJInstanceOfExpression pattern
				&& (pattern.getPatternVariable() != null || pattern.getRecordPattern() != null)
			|| EcoreUtil2.getAllContentsOfType(expression, XJInstanceOfExpression.class)
				.stream().anyMatch(pattern -> pattern.getPatternVariable() != null
					|| pattern.getRecordPattern() != null));
	}

	@Override
	protected LightweightTypeReference appendVariableTypeAndName(
			final XVariableDeclaration varDeclaration, final ITreeAppendable appendable) {
		if (varDeclaration instanceof XJVariableDeclaration customDeclaration) {
			appendSourceAnnotations(customDeclaration.getSourceAnnotations(), appendable);
			if (varDeclaration.getType() == null) {
				final var type = getLightweightType(varDeclaration.getRight());
				final var tracedAppendable = appendable.trace(varDeclaration);
				if (customDeclaration.isFinal()) {
					tracedAppendable.append(FINAL_MODIFIER);
				}
				tracedAppendable.append("var ");
				tracedAppendable.append(declareVariable(varDeclaration, varDeclaration.getName(),
					tracedAppendable));
				return type;
			}
		}
		if ("_".equals(varDeclaration.getName())) {
			if (!varDeclaration.isWriteable()) {
				appendable.append(FINAL_MODIFIER);
			}
			serialize(varDeclaration.getType(), varDeclaration, appendable);
			appendable.append(" _");
			return getLightweightType((JvmIdentifiableElement) varDeclaration);
		}
		if (varDeclaration instanceof XJVariableDeclaration customDeclaration
				&& !customDeclaration.getArrayDimensions().isEmpty()) {
			super.appendVariableTypeAndName(varDeclaration, appendable);
			appendArrayDeclaratorDimensions(customDeclaration.getArrayDimensions().size(), appendable);
			return getLightweightType((XExpression) varDeclaration);
		}
		if (varDeclaration instanceof XJAdditionalXVariableDeclaration additional
				&& !additional.getArrayDimensions().isEmpty()) {
			super.appendVariableTypeAndName(varDeclaration, appendable);
			appendArrayDeclaratorDimensions(additional.getArrayDimensions().size(), appendable);
			return getLightweightType((XExpression) varDeclaration);
		}
		return super.appendVariableTypeAndName(varDeclaration, appendable);
	}

	private String declareVariable(final JvmIdentifiableElement variable, final String name,
			final ITreeAppendable appendable) {
		return "_".equals(name) ? name : appendable.declareVariable(variable, makeJavaIdentifier(name));
	}

	private void appendArrayDeclaratorDimensions(final int dimensions,
			final ITreeAppendable appendable) {
		for (var i = 0; i < dimensions; i++) {
			appendable.append("[]");
		}
	}

	@Override
	protected void _toJavaStatement(final XIfExpression expression,
			final ITreeAppendable appendable, final boolean isReferenced) {
		if (!(expression instanceof XJConditionalExpression conditional)
				|| !needsNativeConditional(conditional)) {
			super._toJavaStatement(expression, appendable, isReferenced);
		}
	}

	private boolean needsNativeConditional(final XJConditionalExpression expression) {
		final var part = EcoreUtil2.getContainerOfType(expression, XJCasePart.class);
		return containsPattern(expression)
			|| containsNativeCompoundAssignment(expressionRoot(expression))
			|| part != null && EcoreUtil.isAncestor(part.getCase(), expression);
	}

	private boolean isNativeCompoundAssignment(final XExpression expression) {
		return expression instanceof XBinaryOperation operation
			&& operation.isReassignFirstArgument()
			&& (operation.getLeftOperand() instanceof XJArrayAccessExpression
				|| JbaseOperatorMapping.SHIFT_ASSIGNMENTS.contains(
					operation.getConcreteSyntaxFeatureName())
				|| isNarrowNumericCompoundAssignment(operation));
	}

	private boolean isNarrowNumericCompoundAssignment(final XBinaryOperation operation) {
		return switch (getLightweightType(operation.getLeftOperand()).getIdentifier()) {
			case "byte", "short", "char" -> true;
			default -> false;
		};
	}

	private boolean containsNativeCompoundAssignment(final XExpression expression) {
		return isNativeCompoundAssignment(expression)
			|| EcoreUtil2.getAllContentsOfType(expression, XBinaryOperation.class)
				.stream().anyMatch(this::isNativeCompoundAssignment);
	}

	private void compileNativeConditional(final XJConditionalExpression expression,
			final ITreeAppendable appendable) {
		appendable.append("(");
		internalToJavaExpression(expression.getIf(), appendable);
		appendable.append(" ? ");
		internalToJavaExpression(expression.getThen(), appendable);
		appendable.append(" : ");
		internalToJavaExpression(expression.getElse(), appendable);
		appendable.append(")");
	}

	@Override
	protected boolean internalCanCompileToJavaExpression(final XExpression expression,
			final ITreeAppendable appendable) {
		if (isNativeCompoundAssignment(expression)) {
			return true;
		}
		if (expression instanceof XSwitchExpression) {
			return true;
		}
		if (expression instanceof XJConditionalExpression conditional
				&& needsNativeConditional(conditional)) {
			return true;
		}
		return super.internalCanCompileToJavaExpression(expression, appendable);
	}

	private void compileJavaExpression(XJArrayConstructorCall call, ITreeAppendable b) {
		if (call.getArrayLiteral() == null) {
			// otherwise we simply compile the array literal
			// assuming that no dimension expression has been specified
			// (checked by the validator)
			b.append("new ");
			appendSourceAnnotations(call.getSourceAnnotations(), b);
			b.append(call.getType());
		}
		compileArrayAccess(call, b);
	}

	private void compileJavaExpression(XJArrayAccessExpression arrayAccess, ITreeAppendable b) {
		internalToConvertedExpression(arrayAccess.getArray(), b);
		compileArrayAccess(arrayAccess, b);
	}

	/**
	 * Always compile into a char literal (we've already type checked that, and we
	 * can assign it also to numeric variables as in Java).
	 * 
	 * @param literal
	 * @param appendable
	 */
	private void compileJavaExpression(XJCharLiteral literal, ITreeAppendable appendable) {
		String javaString = Strings.convertToJavaString(literal.getValue(), true);
		appendable.append("'").append(javaString).append("'");
	}

	@Override
	protected void assignmentToJavaExpression(XAssignment expr, ITreeAppendable b, boolean isExpressionContext) {
		if (expr instanceof XJAssignment assignment && assignment.isParenthesized()) {
			compileParenthesizedAssignment(assignment, b, isExpressionContext);
			return;
		}
		if (expr.getAssignable() instanceof XJArrayAccessExpression access) {
			compileArrayAssignment(expr, access, b, isExpressionContext);
			return;
		}
		final JvmIdentifiableElement feature = expr.getFeature();
		if (!(feature instanceof JvmOperation)) {
			compileVariableAssignment(expr, feature, b, isExpressionContext);
			return;
		}

		super.assignmentToJavaExpression(expr, b, isExpressionContext);
	}

	private void compileParenthesizedAssignment(final XJAssignment assignment,
			final ITreeAppendable appendable, final boolean isExpressionContext) {
		if (isExpressionContext) {
			appendable.append("(");
		}
		appendable.append("(").append(getAssignmentVariableName(assignment.getFeature(), appendable))
			.append(") = ");
		internalToJavaExpression(assignment.getValue(), appendable);
		if (isExpressionContext) {
			appendable.append(")");
		}
	}

	/** Emits the access directly so Java evaluates its receiver and index once. */
	private void compileArrayAssignment(final XAssignment assignment,
			final XJArrayAccessExpression access, final ITreeAppendable appendable,
			final boolean isExpressionContext) {
		if (isExpressionContext) {
			appendable.append("(");
		}
		compileJavaExpression(access, appendable);
		appendable.append(" = ");
		internalToJavaExpression(assignment.getValue(), appendable);
		if (isExpressionContext) {
			appendable.append(")");
		}
	}

	private void compileVariableAssignment(final XAssignment assignment,
			final JvmIdentifiableElement feature, final ITreeAppendable appendable,
			final boolean isExpressionContext) {
		final boolean parenthesize = needsArgumentParentheses(assignment);
		if (parenthesize) {
			appendable.append("(");
		}
		if (feature instanceof JvmField) {
			appendReceiver(assignment, appendable, isExpressionContext);
			appendable.append(".");
			appendFeatureCall(assignment, appendable);
		} else {
			appendable.append(getAssignmentVariableName(feature, appendable));
		}
		compileArrayAccess(assignment, appendable);
		appendable.append(" = ");
		internalToJavaExpression(assignment.getValue(), appendable);
		if (parenthesize) {
			appendable.append(")");
		}
	}

	private boolean needsArgumentParentheses(final XAssignment assignment) {
		if (!(assignment.eContainer() instanceof XAbstractFeatureCall)) {
			return false;
		}
		final EStructuralFeature containingFeature = assignment.eContainingFeature();
		return containingFeature != XbasePackage.Literals.XFEATURE_CALL__FEATURE_CALL_ARGUMENTS
			&& containingFeature != XbasePackage.Literals.XMEMBER_FEATURE_CALL__MEMBER_CALL_ARGUMENTS;
	}

	private String getAssignmentVariableName(final JvmIdentifiableElement feature,
			final ITreeAppendable appendable) {
		return (feature.eContainer() instanceof XJInstanceOfExpression
			|| feature.eContainer() instanceof XJCasePart || feature instanceof XJComponentPattern)
			? feature.getSimpleName() : appendable.getName(feature);
	}

	@Override
	protected boolean canCompileToJavaBasicForStatement(final XBasicForLoopExpression expression,
			final ITreeAppendable appendable) {
		// A saved boolean condition would put the pattern outside the loop body scope.
		return containsPattern(expression.getExpression())
			|| super.canCompileToJavaBasicForStatement(expression, appendable);
	}

	/** Preserves the additional declarations parsed as part of the first for initializer. */
	@Override
	protected void toJavaBasicForStatement(XBasicForLoopExpression expr,
			ITreeAppendable b, boolean isReferenced) {
		ITreeAppendable loopAppendable = b.trace(expr);
		loopAppendable.openPseudoScope();
		loopAppendable.newLine().append("for (");

		EList<XExpression> initExpressions = expr.getInitExpressions();
		XExpression firstInitExpression = IterableExtensions.head(initExpressions);
		if (firstInitExpression instanceof XJVariableDeclaration variableDeclaration) {
			LightweightTypeReference type = appendVariableTypeAndName(variableDeclaration, loopAppendable);
			loopAppendable.append(" = ");
			if (variableDeclaration.getRight() != null) {
				compileAsJavaExpression(variableDeclaration.getRight(), loopAppendable, type);
			} else {
				appendDefaultLiteral(loopAppendable, type);
			}
			// custom implementation since possible additional declarations are contained (i.e., parsed)
			// in JavamXVariableDeclaration
			handleForStatementAdditionalVariables(variableDeclaration, type, loopAppendable);
		} else {
			for (int i = 0; i < initExpressions.size(); i++) {
				if (i != 0) {
					loopAppendable.append(", ");
				}
				XExpression initExpression = initExpressions.get(i);
				if (isNativeCompoundAssignment(initExpression)) {
					featureCalltoJavaExpression((XAbstractFeatureCall) initExpression,
						loopAppendable, false);
				} else {
					compileAsJavaExpression(initExpression, loopAppendable,
						getLightweightType(initExpression));
				}
			}
		}

		loopAppendable.append(";");

		XExpression expression = expr.getExpression();
		if (expression != null) {
			loopAppendable.append(" ");
			internalToJavaExpression(expression, loopAppendable);
		}
		loopAppendable.append(";");

		compileForUpdateExpressions(expr.getUpdateExpressions(), loopAppendable);
		loopAppendable.append(") {").increaseIndentation();

		XExpression eachExpression = expr.getEachExpression();
		internalToJavaStatement(eachExpression, loopAppendable, false);

		loopAppendable.decreaseIndentation().newLine().append("}");
		loopAppendable.closeScope();
	}

	private void compileForUpdateExpressions(final EList<XExpression> updateExpressions,
			final ITreeAppendable loopAppendable) {
		for (int i = 0; i < updateExpressions.size(); i++) {
			if (i != 0) {
				loopAppendable.append(",");
			}
			loopAppendable.append(" ");
			XExpression updateExpression = updateExpressions.get(i);
			if (updateExpression instanceof XAbstractFeatureCall call
					&& (getLightweightType(call).isPrimitiveVoid()
						|| isNativeCompoundAssignment(call))) {
				featureCalltoJavaExpression(call, loopAppendable, false);
			} else {
				internalToJavaExpression(updateExpression, loopAppendable);
			}
		}
	}

	private void handleForStatementAdditionalVariables(XJVariableDeclaration variableDeclaration,
			LightweightTypeReference type, ITreeAppendable loopAppendable) {
		// custom implementation since possible additional declarations are contained (i.e., parsed)
		// in JavamXVariableDeclaration
		EList<XVariableDeclaration> additionalVariables = variableDeclaration.getAdditionalVariables();
		for (int i = 0; i < additionalVariables.size(); i++) {
			loopAppendable.append(", ");
			XVariableDeclaration initExpression = additionalVariables.get(i);
			loopAppendable.append(declareVariable(initExpression, initExpression.getName(), loopAppendable));
			loopAppendable.append(" = ");
			if (initExpression.getRight() != null) {
				compileAsJavaExpression(initExpression.getRight(), loopAppendable, type);
			} else {
				appendDefaultLiteral(loopAppendable, type);
			}
		}
	}

	/**
	 * Overridden to deal with branching instructions.
	 * 
	 * @see XbaseCompiler#toJavaWhileStatement(XBasicForLoopExpression, ITreeAppendable, boolean)
	 */
	@Override
	protected void toJavaWhileStatement(XBasicForLoopExpression expr,
			ITreeAppendable b, boolean isReferenced) {
		ITreeAppendable loopAppendable = b.trace(expr);
		
		boolean needBraces = !bracesAreAddedByOuterStructure(expr);
		if (needBraces) {
			loopAppendable.newLine().increaseIndentation().append("{");
			loopAppendable.openPseudoScope();
		}
		
		EList<XExpression> initExpressions = expr.getInitExpressions();
		for (int i = 0; i < initExpressions.size(); i++) {
			XExpression initExpression = initExpressions.get(i);
			
			// custom implementation
			// since a for statement cannot be used as expression we don't need
			// any special treatment for the last expression
			
			internalToJavaStatement(initExpression, loopAppendable, false);
			
		}

		final String varName = loopAppendable.declareSyntheticVariable(expr, "_while");
		
		XExpression expression = expr.getExpression();
		if (expression != null) {
			internalToJavaStatement(expression, loopAppendable, true);
			loopAppendable.newLine().append("boolean ").append(varName).append(" = ");
			internalToJavaExpression(expression, loopAppendable);
			loopAppendable.append(";");
		} else {
			loopAppendable.newLine().append("boolean ").append(varName).append(ASSIGNED_TRUE);
		}
		loopAppendable.newLine();
		final var labeledStatement = EcoreUtil2.getContainerOfType(
			expr, XJLabeledStatement.class);
		if (labeledStatement != null && labeledStatement.getStatement() == expr) {
			// The source label must remain attached to the loop after this for is lowered.
			loopAppendable.append(labeledStatement.getName()).append(": ");
		}
		loopAppendable.append("while (");
		loopAppendable.append(varName);
		loopAppendable.append(") {").increaseIndentation();
		loopAppendable.openPseudoScope();
		
		XExpression eachExpression = expr.getEachExpression();
		internalToJavaStatement(eachExpression, loopAppendable, false);
		
		// custom implementation:
		// if the each expression contains sure branching statements then
		// we must not generate the update expression and the check expression
		// not that we don't check if eachExpression is early exit: if it was,
		// then we'd get a validation error for unreachable statement,
		// see jbase.tests.JbaseValidatorTest.testDeadCodeInForLoopTranslatedToJavaWhileEarlyExit
		if (!branchingStatementDetector.isSureBranchStatement(eachExpression)) {
			EList<XExpression> updateExpressions = expr.getUpdateExpressions();
			
			for (XExpression updateExpression : updateExpressions) {
				internalToJavaStatement(updateExpression, loopAppendable, false);
			}

			if (expression != null) {
				internalToJavaStatement(expression, loopAppendable, true);
				loopAppendable.newLine().append(varName).append(" = ");
				internalToJavaExpression(expression, loopAppendable);
				loopAppendable.append(";");
			} else {
				loopAppendable.newLine().append(varName).append(ASSIGNED_TRUE);
			}
		}
		
		loopAppendable.closeScope();
		loopAppendable.decreaseIndentation().newLine().append("}");
		
		if (needBraces) {
			loopAppendable.closeScope();
			loopAppendable.decreaseIndentation().newLine().append("}");
		}
	}

	/**
	 * In our Java-like switch statement we can always compile into Java switch.
	 * 
	 * @see XbaseCompiler#_toJavaStatement(XSwitchExpression, ITreeAppendable, boolean)
	 */
	@Override
	protected void _toJavaStatement(XSwitchExpression expr, ITreeAppendable b, boolean isReferenced) {
		if (JbaseSwitches.isExpression(expr)) {
			internalToJavaStatement(expr.getSwitch(), b, true);
		} else if (JbaseSwitches.isEnhanced(expr)) {
			internalToJavaStatement(expr.getSwitch(), b, true);
			b.newLine();
			compileEnhancedSwitch(expr, b);
		} else {
			_toJavaSwitchStatement(expr, b, isReferenced);
		}
	}

	/** Preserve Java rules, patterns and yield instead of lowering to if/else chains. */
	private void compileEnhancedSwitch(final XSwitchExpression expression,
			final ITreeAppendable appendable) {
		appendable.append("switch (");
		internalToJavaExpression(expression.getSwitch(), appendable);
		appendable.append(") {").increaseIndentation();
		final var defaultBody = expression.getDefault();
		var defaultPending = defaultBody != null;
		final var defaultNode = NodeModelUtils.getNode(defaultBody);
		for (final var original : expression.getCases()) {
			final var part = (XJCasePart) original;
			// Default may occur between cases; the inherited Xbase model stores it separately.
			final var node = NodeModelUtils.getNode(part);
			if (defaultPending && node.getOffset() > defaultNode.getOffset()) {
				compileSwitchDefault((XJSwitchExpression) expression, appendable);
				defaultPending = false;
			}
			appendable.openPseudoScope();
			appendable.newLine().append("case ");
			compileCaseLabels(part, appendable);
			compileSwitchBody(expression, part.getThen(), part.isArrow(), appendable);
			appendable.closeScope();
		}
		if (defaultPending) {
			compileSwitchDefault((XJSwitchExpression) expression, appendable);
		}
		appendable.decreaseIndentation().newLine().append("}");
	}

	private void compileCaseLabels(final XJCasePart part, final ITreeAppendable appendable) {
		if (part.getTypeGuard() != null) {
			final var patterns = JbaseSwitches.patterns(part).iterator();
			while (patterns.hasNext()) {
				compileCasePattern(patterns.next(), appendable);
				if (patterns.hasNext()) {
					appendable.append(", ");
				}
			}
			if (part.getCase() != null) {
				appendable.append(" when ");
				internalToJavaExpression(part.getCase(), appendable);
			}
		} else {
			internalToJavaExpression(part.getCase(), appendable);
			for (final var label : part.getAdditionalLabels()) {
				appendable.append(", ");
				internalToJavaExpression(label, appendable);
			}
		}
	}

	private void compileCasePattern(final CasePattern pattern, final ITreeAppendable appendable) {
		if (pattern.isFinal()) {
			appendable.append(FINAL_MODIFIER);
		}
		getTypeReferenceSerializer().serialize(pattern.type(), pattern.type().eContainer(), appendable);
		if (pattern.recordPattern() != null) {
			compileRecordPattern(pattern.recordPattern(), appendable);
		} else {
			appendable.append(" ").append(pattern.variable().getName());
		}
	}

	private void compileSwitchDefault(final XJSwitchExpression expression,
			final ITreeAppendable appendable) {
		appendable.openPseudoScope();
		appendable.newLine().append(expression.isNullDefault() ? "case null, default" : "default");
		compileSwitchBody(expression, expression.getDefault(),
			expression.isDefaultArrow(), appendable);
		appendable.closeScope();
	}

	private void compileSwitchBody(final XSwitchExpression expression, final XExpression body,
			final boolean arrow, final ITreeAppendable appendable) {
		appendable.append(arrow ? " -> {" : ":").increaseIndentation();
		if (JbaseSwitches.isExpression(expression) && arrow
				&& body instanceof XJSemicolonStatement statement
				&& !(statement.getExpression() instanceof XThrowExpression)) {
			if (!canCompileToJavaExpression(statement.getExpression(), appendable)) {
				internalToJavaStatement(statement.getExpression(), appendable, true);
			}
			appendable.newLine().append("yield ");
			internalToJavaExpression(statement.getExpression(), appendable);
			appendable.append(";");
		} else {
			// Blocks are already delimited by the rule. Compile their contents in this scope.
			if (body instanceof XBlockExpression block) {
				for (final var child : block.getExpressions()) {
					internalToJavaStatement(child, appendable, false);
				}
			} else {
				internalToJavaStatement(body, appendable, false);
			}
		}
		appendable.decreaseIndentation();
		if (arrow) {
			appendable.newLine().append("}");
		}
	}

	/**
	 * Since we want Java switch statement, the compilation is simpler and does
	 * not append break automatically.
	 * 
	 * @see XbaseCompiler#_toJavaSwitchStatement(XSwitchExpression, ITreeAppendable, boolean)
	 */
	@Override
	protected void _toJavaSwitchStatement(XSwitchExpression expr, ITreeAppendable b, boolean isReferenced) {
		final String switchResultName = declareSwitchResultVariable(expr, b, isReferenced);
		internalToJavaStatement(expr.getSwitch(), b, true);
		final String variableName = declareLocalVariable(expr, b);
		
		b.newLine().append("switch (").append(variableName).append(") {").increaseIndentation();
		for (XCasePart casePart : expr.getCases()) {
			ITreeAppendable caseAppendable = b.trace(casePart, true);
			caseAppendable.newLine().increaseIndentation().append("case ");
			
			ITreeAppendable conditionAppendable = caseAppendable.trace(casePart.getCase(), true);
			internalToJavaExpression(casePart.getCase(), conditionAppendable);
			
			caseAppendable.append(":");
			XExpression then = casePart.getThen();
			executeThenPart(expr, switchResultName, then, caseAppendable, isReferenced);
			caseAppendable.decreaseIndentation();
		}
		if (expr.getDefault() != null) {
			ILocationData location = getLocationOfDefault(expr);
			ITreeAppendable defaultAppendable = b.trace(location);
			
			defaultAppendable.newLine().increaseIndentation().append("default:");

			defaultAppendable.openPseudoScope();
			executeThenPart(expr, switchResultName, expr.getDefault(), defaultAppendable, isReferenced);
			defaultAppendable.closeScope();

			defaultAppendable.decreaseIndentation();
		}
		b.decreaseIndentation().newLine().append("}");
	}

	/**
	 * Preserves blank locals that cannot receive a synthetic initializer. Final locals must
	 * remain blank so their permitted assignment stays their first Java assignment; captured
	 * locals need the same treatment to preserve effective-final semantics.
	 */
	@Override
	protected void _toJavaStatement(XVariableDeclaration varDeclaration,
			ITreeAppendable b, boolean isReferenced) {
		if (varDeclaration.getRight() == null
				&& (isBlankFinalLocal(varDeclaration) || isCapturedLocal(varDeclaration))) {
			// A synthetic initializer would make the subsequent Java assignment
			// a reassignment, preventing capture of an effectively final local.
			b.newLine();
			appendVariableTypeAndName(varDeclaration, b);
			b.append(";");
		} else {
			super._toJavaStatement(varDeclaration, b, isReferenced);
		}
		
		if (varDeclaration instanceof XJVariableDeclaration customVar) {
			for (XVariableDeclaration additional : customVar.getAdditionalVariables()) {
				_toJavaStatement(additional, b, isReferenced);
			}
		}
	}

	/** Identifies explicit final declarations whose first assignment must remain in Java. */
	private boolean isBlankFinalLocal(final XVariableDeclaration variable) {
		return !variable.isWriteable();
	}

	/**
	 * Conservatively detects an external local used in a closure or class body, including
	 * method references. This syntactic query preserves blank declarations; JbaseValidator
	 * decides whether a use is an actual capture and is effectively final.
	 */
	private boolean isCapturedLocal(final XVariableDeclaration variable) {
		return XbaseUsageCrossReferencer.find(variable, EcoreUtil.getRootContainer(variable))
			.stream().anyMatch(reference -> {
				var closure = EcoreUtil2.getContainerOfType(reference.getEObject(), XClosure.class);
				var body = EcoreUtil2.getContainerOfType(reference.getEObject(),
					XJAnonymousClassBody.class);
				return closure != null && !EcoreUtil.isAncestor(closure, variable)
					|| body != null && !EcoreUtil.isAncestor(body, variable);
			});
	}

	/**
	 * Specialized for prefix operator and unary expression
	 * 
	 * @see FeatureCallCompiler#featureCalltoJavaExpression(XAbstractFeatureCall, ITreeAppendable, boolean)
	 */
	@Override
	protected void featureCalltoJavaExpression(XAbstractFeatureCall call,
			ITreeAppendable b, boolean isExpressionContext) {
		if (call instanceof XBinaryOperation operation && isNativeCompoundAssignment(operation)) {
			compileNativeCompoundAssignment(operation, b, isExpressionContext);
			return;
		} else if (call instanceof XJPrefixOperation prefixOperation) {
			// we can't simply retrieve the inline annotations as it is done
			// for postfix operations, since postfix operations are already mapped to
			// postfix methods operator_plusPlus and operator_minusMinus
			JvmIdentifiableElement feature = call.getFeature();
			if (feature.getSimpleName().endsWith("plusPlus")) {
				b.append("++");
			} else {
				// the only other possibility is minus minus
				b.append("--");
			}
			appendArgument(prefixOperation.getOperand(), b);
			return;
		} else if (call instanceof XUnaryOperation unaryOperation) {
			final StringBuilder builder = new StringBuilder();
			boolean specialHandling = expressionHelper.specialHandling(unaryOperation,
				new BaseCase() {
					@Override
					public Boolean apply(XUnaryOperation op, XNumberLiteral lit) {
						builder.append(op.getConcreteSyntaxFeatureName() + lit.getValue());
						return true;
					}
				},
				new StepCase() {
					@Override
					public void accept(XUnaryOperation op) {
						builder.insert(0, op.getConcreteSyntaxFeatureName() + "(").append(')');
					}
				}
			);
			if (specialHandling) {
				b.append(builder);
				return;
			}
		}

		super.featureCalltoJavaExpression(call, b, isExpressionContext);
	}

	private void compileNativeCompoundAssignment(final XBinaryOperation operation,
			final ITreeAppendable b, final boolean isExpressionContext) {
		// Native syntax evaluates receiver/index once and preserves implicit narrowing.
		if (isExpressionContext) {
			b.append("(");
		}
		if (operation.getLeftOperand() instanceof XJArrayAccessExpression access) {
			compileJavaExpression(access, b);
		} else {
			// Emit the lvalue directly, without the operator's unboxing conversion.
			featureCalltoJavaExpression((XAbstractFeatureCall) operation.getLeftOperand(), b, true);
		}
		b.append(" ").append(operation.getConcreteSyntaxFeatureName()).append(" ");
		internalToJavaExpression(operation.getRightOperand(), b);
		if (isExpressionContext) {
			b.append(")");
		}
	}

	/**
	 * Customized for our special treatment of some unary operations
	 * 
	 * @param expr
	 * @param b
	 * @param recursive
	 * @return
	 */
	@Override
	protected boolean isVariableDeclarationRequired(XExpression expr, ITreeAppendable b, boolean recursive) {
		// Hoisting a negated match (or an operand using its binding) into a
		// boolean temporary destroys Java's flow scope. Keep its expression intact.
		// The same applies to evaluation order around native array assignments.
		final var root = expressionRoot(expr);
		if (containsPattern(root) || containsNativeCompoundAssignment(root)) {
			return false;
		}
		if (expr instanceof XUnaryOperation unaryOperation) {
			return !expressionHelper.specialHandling(unaryOperation)
				&& !isConstantNarrowingAssignment(unaryOperation,
					getAssignmentTargetType(unaryOperation));
		} else if (expr instanceof XJClassObject ||
			EcoreUtil2.getContainerOfType(expr, XJTryWithResourcesVariableDeclaration.class) != null) {
			// there must be no intermediate expressions in the context of the
			// try-with-resources' resource declaration
			return false;
		}
		return super.isVariableDeclarationRequired(expr, b, recursive);
	}

	@Override
	protected void _toJavaStatement(final XTryCatchFinallyExpression expression,
			final ITreeAppendable appendable, final boolean isReferenced) {
		if (!(expression instanceof XJTryWithResourcesStatement statement)
				|| statement.getResources().stream()
					.noneMatch(XJTryWithResourcesExistingResource.class::isInstance)) {
			super._toJavaStatement(expression, appendable, isReferenced);
			return;
		}
		final var resources = statement.getResources();

		appendable.newLine().trace(expression, false).append("try (");
		for (var i = 0; i < resources.size(); i++) {
			final var resource = resources.get(i);
			if (resource instanceof XJTryWithResourcesExistingResource existingResource) {
				internalToJavaExpression(existingResource.getRight(), appendable);
			} else {
				resource.setWriteable(false);
				final var type = appendVariableTypeAndName(resource, appendable);
				appendable.append(" = ");
				compileAsJavaExpression(resource.getRight(), appendable, type);
			}
			if (i < resources.size() - 1) {
				appendable.append("; ");
			}
		}
		appendable.append(") {").increaseIndentation();
		appendable.declareSyntheticVariable(Tuples.pair(expression, "_caughtThrowables"), "_ts");
		internalToJavaStatement(expression.getExpression(), appendable, false);
		appendable.decreaseIndentation().newLine().append("}");
		appendCatchAndFinally(expression, appendable, isReferenced);
	}

	private XExpression expressionRoot(final XExpression expression) {
		var root = expression;
		while (root.eContainer() instanceof XExpression parent
				&& !(parent instanceof XBlockExpression)
				&& !(parent instanceof XJSemicolonStatement)
				&& (!(parent instanceof XIfExpression)
					|| parent instanceof XJConditionalExpression)
				&& !(parent instanceof XClosure)) {
			root = parent;
		}
		return root;
	}

	private void compileArrayAccess(XExpression expr, ITreeAppendable b) {
		if (expr instanceof XJArrayAccess access) {
			for (XExpression index : access.getIndexes()) {
				b.append("[");
				internalToJavaExpression(index, b);
				b.append("]");
			}
		}
	}

	/**
	 * Specialization for {@link XJArrayConstructorCall} since it can
	 * have dimensions without dimension expression (index).
	 * 
	 * @param cons
	 * @param b
	 */
	private void compileArrayAccess(XJArrayConstructorCall cons, ITreeAppendable b) {
		XJArrayLiteral arrayLiteral = cons.getArrayLiteral();

		if (arrayLiteral != null) {
			internalToJavaExpression(arrayLiteral, b);
		} else {
			Iterable<XExpression> dimensionsAndIndexes = modelUtil.arrayDimensionIndexAssociations(cons);
			final var dimensions = cons.getDimensions().iterator();
			for (XExpression e : dimensionsAndIndexes) {
				final var dimension = dimensions.next();
				if (!dimension.getSourceAnnotations().isEmpty()) {
					b.append(" ");
				}
				appendSourceAnnotations(dimension.getSourceAnnotations(), b);
				b.append("[");
				if (e != null) {
					internalToJavaExpression(e, b);
				}
				b.append("]");
			}
		}
	}

	/**
	 * Emits constructor type-use annotations before the constructed type name.
	 *
	 * @param call the constructor call being compiled
	 * @param appendable the output receiving generated Java
	 */
	@Override
	protected void appendConstructedTypeName(final XConstructorCall call,
			final ITreeAppendable appendable) {
		appendSourceAnnotations(((XJConstructorCall) call).getSourceAnnotations(), appendable);
		super.appendConstructedTypeName(call, appendable);
	}

	/**
	 * Emits source annotations before the generated catch parameter declaration.
	 *
	 * @param clause the catch clause being compiled
	 * @param parameterType the type used for the generated parameter
	 * @param parameterName the generated parameter name
	 * @param appendable the output receiving generated Java
	 */
	@Override
	protected void appendCatchClauseParameter(final XCatchClause clause,
			final JvmTypeReference parameterType, final String parameterName,
			final ITreeAppendable appendable) {
		appendSourceAnnotations(
			((XJJvmFormalParameter) clause.getDeclaredParam()).getSourceAnnotations(), appendable);
		super.appendCatchClauseParameter(clause, parameterType, parameterName, appendable);
	}

	/**
	 * Preserves annotated catch aliases even when their variable is unused.
	 *
	 * <p>Xbase lowers catches to type checks and normally omits an unused alias. An annotation
	 * belongs to the source declaration, so an annotated unused parameter needs its alias
	 * emitted; other catches retain Xbase's standard lowering.
	 */
	@Override
	protected void appendCatchClause(final XCatchClause clause,
			final boolean ignoredParentIsReferenced,
			final String parentVariable, final ITreeAppendable appendable) {
		final var parameter = clause.getDeclaredParam();
		final var sourceParameter = (XJJvmFormalParameter) parameter;
		if (!"_".equals(parameter.getName()) && (sourceParameter.getSourceAnnotations().isEmpty()
				|| !XbaseUsageCrossReferencer.find(parameter, clause.getExpression()).isEmpty())) {
			super.appendCatchClause(clause, ignoredParentIsReferenced, parentVariable, appendable);
			return;
		}

		final var type = parameter.getParameterType();
		final var name = declareVariable(parameter, parameter.getName(), appendable);
		appendable.append("if (");
		var typeToUse = type;
		if (type instanceof JvmSynonymTypeReference synonym) {
			// Multi-catch aliases are lowered to a disjunction of instanceof checks.
			final var references = synonym.getReferences();
			for (var index = 0; index < references.size(); index++) {
				if (index > 0) {
					appendable.append(" || ");
				}
				appendable.append(parentVariable).append(INSTANCEOF_OPERATOR);
				serialize(references.get(index), clause, appendable);
			}
			typeToUse = resolveSynonymType(synonym, clause);
		} else {
			appendable.append(parentVariable).append(INSTANCEOF_OPERATOR);
			serialize(type, clause, appendable);
		}
		appendable.append(") {");
		appendable.increaseIndentation();
		final var withDebugging = appendable.trace(clause, true);
		final var parameterAppendable = withDebugging.trace(parameter);
		appendCatchClauseParameter(clause, typeToUse, name, parameterAppendable.newLine());
		withDebugging.append(" = (");
		serialize(typeToUse, clause, withDebugging);
		withDebugging.append(")").append(parentVariable).append(";");
		internalToJavaStatement(clause.getExpression(), withDebugging, false);
		closeBlock(appendable);
	}

	/**
	 * Emits lambda parameter annotations and explicit Jbase parameter types.
	 *
	 * <p>The native-lambda path writes parameter declarations directly instead of using
	 * {@code appendClosureParameter}, so this method mirrors Xbase's lambda emission while
	 * preserving source annotations and its varargs and scope handling.
	 */
	@Override
	protected ITreeAppendable toLambda(final XClosure closure, final ITreeAppendable appendable,
			final LightweightTypeReference type, final JvmOperation operation,
			final boolean isReferenced) {
		if (isReferenced) {
			appendable.append("((").append(type).append(")");
		}
		appendable.openPseudoScope();
		appendable.append("(");
		try {
			appendLambdaParameters(closure, appendable, type, operation);
			appendable.append(") -> {");
			appendable.increaseIndentation();
			final var returnType = getClosureOperationReturnType(type, operation);
			compile(closure.getExpression(), appendable, returnType,
				new HashSet<>(operation.getExceptions()));
			closeBlock(appendable);
		} finally {
			appendable.closeScope();
		}
		if (isReferenced) {
			appendable.append(")");
		}
		return appendable;
	}

	private void appendLambdaParameters(final XClosure closure, final ITreeAppendable appendable,
			final LightweightTypeReference type, final JvmOperation operation) {
		final var parameters = closure.getFormalParameters();
		final var declaredParameters = closure.getDeclaredFormalParameters();
		final var isVarArgs = operation.isVarArgs();
		final var size = parameters.size();
		for (var index = 0; index < size; index++) {
			appendLambdaParameter(parameters.get(index),
				(XJJvmFormalParameter) declaredParameters.get(index), appendable, type, operation,
				index, isVarArgs && index == size - 1,
				index < size - 1);
		}
	}

	private void appendLambdaParameter(final JvmFormalParameter parameter,  // NOSONAR: better to have 8 parameters than to recompute information
			final XJJvmFormalParameter sourceParameter, final ITreeAppendable appendable,
			final LightweightTypeReference type, final JvmOperation operation, final int index,
			final boolean isLastVarArgsParameter, final boolean needsCommaAfterParameter) {
		final var parameterType = getClosureOperationParameterType(type, operation, index);
		appendSourceAnnotations(sourceParameter.getSourceAnnotations(), appendable);
		if (sourceParameter.getParameterType() != null) {
			serialize(sourceParameter.getParameterType(), sourceParameter, appendable);
		} else {
			appendable.append(isLastVarArgsParameter
				? parameterType.getComponentType() : parameterType);
		}
		if (isLastVarArgsParameter && sourceParameter.getParameterType() == null) {
			appendable.append("...");
		}
		appendable.append(" ");
		final var varName = "_".equals(sourceParameter.getName()) ? "_"
			: appendable.declareUniqueNameVariable(parameter, makeJavaIdentifier(parameter.getName()));
		appendable.append(varName);
		for (var dimension = 0; dimension < sourceParameter.getArrayDimensions().size();
				dimension++) {
			appendable.append("[]");
		}
		if (needsCommaAfterParameter) {
			appendable.append(",");
		}
	}

	/**
	 * Emits each source annotation through the regular expression compiler.
	 *
	 * @param annotations annotations to emit
	 * @param appendable the output receiving the annotations
	 */
	void appendSourceAnnotations(final Iterable<XAnnotation> annotations,
			final ITreeAppendable appendable) {
		for (final var annotation : annotations) {
			_toJavaExpression(annotation, appendable);
			appendable.append(" ");
		}
	}

	/**
	 * Emits for-loop parameter annotations and modifiers before its declared or inferred type.
	 */
	@Override
	protected void appendForLoopParameter(XForLoopExpression expr, ITreeAppendable appendable) {
		JvmFormalParameter declaredParam = expr.getDeclaredParam();
		appendSourceAnnotations(((XJJvmFormalParameter) declaredParam).getSourceAnnotations(),
			appendable);
		if (((XJJvmFormalParameter) declaredParam).isFinal()) {
			appendable.append(FINAL_MODIFIER);
		}
		// this is the original code
		JvmTypeReference paramType = getForLoopParameterType(expr);
		final var originalParam = (XJJvmFormalParameter) declaredParam;
		if (originalParam.getParameterType() == null) {
			appendable.append("var");
		} else {
			serialize(paramType, expr, appendable);
		}
		appendable.append(" ");
		final var varName = declareVariable(declaredParam, declaredParam.getName(), appendable);
		appendable.trace(declaredParam, TypesPackage.Literals.JVM_FORMAL_PARAMETER__NAME, 0).append(varName);
	}

}
