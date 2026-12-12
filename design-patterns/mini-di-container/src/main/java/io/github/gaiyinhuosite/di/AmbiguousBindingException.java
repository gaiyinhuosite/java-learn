package io.github.gaiyinhuosite.di;

import java.util.List;

/**
 * More than one bean matches the requested type and qualifier. {@link #candidates()} is sorted
 * and each entry is {@code SimpleName} or {@code SimpleName#qualifier}.
 */
public final class AmbiguousBindingException extends ContainerException {

    private static final long serialVersionUID = 1L;

    private final Class<?> type;
    private final String qualifier;
    private final String[] candidates;
    private final String requiredBy;

    public AmbiguousBindingException(Class<?> type, String qualifier, List<String> candidates, String requiredBy) {
        super(message(type, qualifier, candidates, requiredBy));
        this.type = type;
        this.qualifier = qualifier;
        this.candidates = candidates.toArray(String[]::new);
        this.requiredBy = requiredBy;
    }

    public Class<?> type() {
        return type;
    }

    public String qualifier() {
        return qualifier;
    }

    public List<String> candidates() {
        return List.of(candidates);
    }

    public String requiredBy() {
        return requiredBy;
    }

    private static String message(Class<?> type, String qualifier, List<String> candidates, String requiredBy) {
        StringBuilder text = new StringBuilder("Ambiguous binding for ").append(type.getName());
        if (qualifier != null) {
            text.append(" (qualifier=").append(qualifier).append(')');
        }
        if (requiredBy != null) {
            text.append(", required by ").append(requiredBy);
        }
        text.append(": ").append(candidates);
        return text.toString();
    }
}
