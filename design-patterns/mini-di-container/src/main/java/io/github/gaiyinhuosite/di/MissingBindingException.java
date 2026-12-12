package io.github.gaiyinhuosite.di;

/**
 * Nothing registered is assignable to {@link #type()}, or nothing matches {@link #qualifier()}.
 * {@link #requiredBy()} is the bean being created, or null for a top-level {@code get}.
 */
public final class MissingBindingException extends ContainerException {

    private static final long serialVersionUID = 1L;

    private final Class<?> type;
    private final String qualifier;
    private final String requiredBy;

    public MissingBindingException(Class<?> type, String qualifier, String requiredBy) {
        super(message(type, qualifier, requiredBy));
        this.type = type;
        this.qualifier = qualifier;
        this.requiredBy = requiredBy;
    }

    public Class<?> type() {
        return type;
    }

    public String qualifier() {
        return qualifier;
    }

    public String requiredBy() {
        return requiredBy;
    }

    private static String message(Class<?> type, String qualifier, String requiredBy) {
        StringBuilder text = new StringBuilder("No binding for ").append(type.getName());
        if (qualifier != null) {
            text.append(" (qualifier=").append(qualifier).append(')');
        }
        if (requiredBy != null) {
            text.append(", required by ").append(requiredBy);
        }
        return text.toString();
    }
}
