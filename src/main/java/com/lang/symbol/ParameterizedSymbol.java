package com.lang.symbol;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ParameterizedSymbol extends Symbol {
	private final ClassSymbol base;
	private final List<Symbol> typeArguments;

	public ParameterizedSymbol(ClassSymbol base, List<Symbol> typeArguments) {
		super(base.getName());
		this.base = base;
		this.typeArguments = typeArguments != null
				? Collections.unmodifiableList(new ArrayList<>(typeArguments))
				: Collections.emptyList();
	}

	public ClassSymbol getBase() { return base; }

	public List<Symbol> getTypeArguments() { return typeArguments; }
}