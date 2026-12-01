package com.lang.ast;

import com.lang.symbol.Symbol;
import com.lang.symbol.SymbolScope;
import com.lang.util.Completable;
import com.lang.util.Position;
import com.lang.util.Positioned;

public abstract class Node implements Positioned, Completable {
	public Position position;

	public Symbol symbol;
	public SymbolScope scope;
	public boolean complete = true;

	public Node() {}

	public Node(Position position) { this.position = position; }

	@Override
	public void setPosition(Position position) { this.position = position; }

	@Override
	public Position getPosition() { return position; }

	@Override
	public void setComplete(boolean complete) { this.complete = complete; }

	@Override
	public boolean isComplete() { return complete; }
}