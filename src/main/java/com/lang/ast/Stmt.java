package com.lang.ast;

import com.lang.util.Position;

public abstract class Stmt extends Node {

	public Stmt() {}

	public Stmt(Position position) { super(position); }

	public abstract <T> T accept(StmtVisitor<T> visitor);
}