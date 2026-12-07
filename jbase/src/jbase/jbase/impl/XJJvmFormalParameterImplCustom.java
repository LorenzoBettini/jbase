package jbase.jbase.impl;

import jbase.jbase.XJJvmFormalParameter;

public class XJJvmFormalParameterImplCustom extends XJJvmFormalParameterImpl
		implements XJJvmFormalParameter {

	@Override
	public String getSimpleName() {
		// Xbase leaves elements without a simple name out of local scopes.
		return "_".equals(getName()) ? null : super.getSimpleName();
	}
}
