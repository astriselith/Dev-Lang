package com.lang.symbol;

import java.util.Collections;
import java.util.ArrayList;
import java.util.List;

public abstract class CallableSymbol extends MemberSymbol {

    private final List<TypeParameterSymbol> typeParameters = new ArrayList<>();
    private final List<ParameterSymbol> parameters = new ArrayList<>();
    private Symbol type;

    protected CallableSymbol(String name) {
        super(name);
    }

    public void addTypeParameter(TypeParameterSymbol tp) {
        if (tp != null && !hasTypeParameter(tp.getName()))
            typeParameters.add(tp);
    }

    public void setTypeParameters(List<TypeParameterSymbol> typeParameters) {
        this.typeParameters.clear();
        if (typeParameters != null)
            typeParameters.forEach(this::addTypeParameter);
    }

    public TypeParameterSymbol getTypeParameter(String name) {
        return typeParameters.stream().filter(parameter -> parameter.getName().equals(name))
                .findFirst().orElse(null);
    }

    public List<TypeParameterSymbol> getTypeParameters() {
        return Collections.unmodifiableList(typeParameters);
    }

    public boolean hasTypeParameter(String name) {
        return getTypeParameter(name) != null;
    }

    public boolean hasTypeParameters() {
        return !typeParameters.isEmpty();
    }

    public void addParameter(ParameterSymbol p) {
        if (p != null && !hasParameter(p.getName()))
            parameters.add(p);
    }

    public void setParameters(List<ParameterSymbol> parameters) {
        this.parameters.clear();
        if (parameters != null)
            parameters.forEach(this::addParameter);
    }

    public ParameterSymbol getParameter(String name) {
        return parameters.stream().filter(parameter -> parameter.getName().equals(name))
                .findFirst().orElse(null);
    }

    public List<ParameterSymbol> getParameters() {
        return Collections.unmodifiableList(parameters);
    }

    public boolean hasParameter(String name) {
        return getParameter(name) != null;
    }

    public boolean hasParameters() {
        return !parameters.isEmpty();
    }

    public void setType(Symbol type) {
        this.type = type;
    }

    public Symbol getType() {
        return type;
    }
}