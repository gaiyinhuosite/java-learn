package io.github.gaiyinhuosite.rules.engine;

final class NamedAction implements Action {

    private final String name;
    private final Action body;

    NamedAction(String name, Action body) {
        this.name = name;
        this.body = body;
    }

    @Override
    public void execute(FactContext context) {
        body.execute(context);
    }

    @Override
    public String name() {
        return name;
    }
}
