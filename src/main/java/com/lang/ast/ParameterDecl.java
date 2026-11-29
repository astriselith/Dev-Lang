package com.lang.ast;

import com.lang.util.Position;

public class ParameterDecl extends Decl {
	public Identifier name;
	public Typed type;
	public Expr init;

	public ParameterDecl() {
	}

	public ParameterDecl(Identifier name, Typed type, Expr init, Position position) {
		super(position);
		this.name = name;
		this.type = type;
		this.init = init;
	}

	@Override
	public <T> T accept(DeclVisitor<T> visitor) {
		return visitor.visitParameterDecl(this);
	}

}