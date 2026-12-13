/*******************************************************************************
 * Copyright (c) 2012, 2024 itemis AG (http://www.itemis.eu) and others.
 * This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License 2.0 which is available at
 * http://www.eclipse.org/legal/epl-2.0.
 *
 * SPDX-License-Identifier: EPL-2.0
 *******************************************************************************/
package org.eclipse.xtext.example.domainmodel.ui.tests

import org.eclipse.core.runtime.CoreException
import org.eclipse.xtext.testing.InjectWith
import org.eclipse.xtext.testing.XtextRunner
import org.eclipse.xtext.ui.testing.AbstractContentAssistTest
import org.eclipse.xtext.ui.testing.util.IResourcesSetupUtil
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith

import static extension org.eclipse.xtext.ui.testing.util.LineDelimiters.toPlatform

/**
 * @author Jan Koehnlein - copied and adapted from Xtend
 */
@RunWith(XtextRunner)
@InjectWith(DomainmodelUiInjectorProvider)
class ContentAssistTest extends AbstractContentAssistTest {

	@BeforeClass def static void setUp() throws CoreException {
		AbstractContentAssistTest.setUp()
		// Type proposals use the new project's JDT index, including its JRE libraries.
		IResourcesSetupUtil.waitForJdtIndex()
	}

	@Test def void testImportCompletion() throws Exception {
		newBuilder.append('import java.util.Da').assertText('java.util.Date')
	}

	@Test def void testImportCompletion_1() throws Exception {
		newBuilder.append('import LinkedHashSet').assertText('java.util.LinkedHashSet')
	}

	@Test def void testTypeCompletion() throws Exception {
		newBuilder.append('entity Foo { bar: LinkedHashSet').assertText('java.util.LinkedHashSet')
	}

	@Test def void testEntityTemplateProposal() throws Exception {
		newBuilder.applyProposal("Entity - template for an Entity")
			.expectContent("entity name {\n\t\n}".toPlatform)
	}

	@Test def void testPackageTemplateProposal() throws Exception {
		newBuilder.applyProposal("Package - template for a Package")
			.expectContent("package name {\n\t\n}".toPlatform)
	}

	@Test def testPropertyTemplateProposal() throws Exception {
		'''
			entity E {
				«c»
			}
		'''.assertContentAssistant(#[
			'Operation - template for an Operation',
			'Property - template for a Property',
			'op'
		], 'Property - template for a Property', '''
			entity E {
				propertyName : typeName
			}
		''')
	}

	@Test def testOperationTemplateProposal() throws Exception {
		'''
			entity E {
				«c»
			}
		'''.assertContentAssistant(#[
			'Operation - template for an Operation',
			'Property - template for a Property',
			'op'
		], 'Operation - template for an Operation',
			"entity E {\n\top name (paramType1 paramName1) : returnType {\n\t\t\n\t}\n}\n".toPlatform)
	}
}
