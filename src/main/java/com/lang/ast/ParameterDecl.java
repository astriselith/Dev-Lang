package com.lang.ast;

import com.lang.util.Position;

public class ParameterDecl extends Decl {
	public Identifier name;
	public Typed type;

	public ParameterDecl() {}

	public ParameterDecl(Identifier name, Typed type, Position position) {
		super(position);
		this.name = name;
		this.type = type;
	}

	@Override
	public <T> T accept(DeclVisitor<T> visitor) { return visitor.visitParameterDecl(this); }

}