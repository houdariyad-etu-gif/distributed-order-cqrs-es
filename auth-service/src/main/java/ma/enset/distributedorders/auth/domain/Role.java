package ma.enset.distributedorders.auth.domain;

public enum Role {
    ADMIN,
    USER;

    /** Spring Security's hasRole() prepends this prefix when matching. */
    public String authority() {
        return "ROLE_" + name();
    }
}
