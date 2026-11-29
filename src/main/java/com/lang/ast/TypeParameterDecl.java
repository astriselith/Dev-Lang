package com.lang.ast;

import java.util.List;

import com.lang.util.Position;

public class TypeParameterDecl extends Decl {
	public Identifier name;
	public List<Typed> bounds;

	public TypeParameterDecl() {
	}

	public TypeParameterDecl(Identifier name, List<Typed> bounds,
			Position position) {
		super(position);
		this.name = name;
		this.bounds = bounds;
	}

	@Override
	public <T> T accept(DeclVisitor<T> visitor) {
		return visitor.visitTypeParameterDecl(this);
	}

}