package model;

/**
 * Base class representing a system user.
 * Admin and Customer extend this class.
 */
public abstract class User {
    private final String id;
    private final String role;
    private final String salt;
    private final String passwordHash;
    private int failedAttempts;
    private long lockedUntilMillis;
    private boolean active;
    private String email;

    public User(String id, String role, String salt, String passwordHash,
                int failedAttempts, long lockedUntilMillis, boolean active) {
        this(id, role, salt, passwordHash, failedAttempts, lockedUntilMillis, active, "");
    }

    public User(String id, String role, String salt, String passwordHash,
                int failedAttempts, long lockedUntilMillis, boolean active, String email) {
        this.id = id;
        this.role = role;
        this.salt = salt;
        this.passwordHash = passwordHash;
        this.failedAttempts = failedAttempts;
        this.lockedUntilMillis = lockedUntilMillis;
        this.active = active;
        this.email = email == null ? "" : email;
    }

    public String getId() {
        return id;
    }

    public String getRole() {
        return role;
    }

    public String getSalt() {
        return salt;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public int getFailedAttempts() {
        return failedAttempts;
    }

    public void setFailedAttempts(int failedAttempts) {
        this.failedAttempts = failedAttempts;
    }

    public long getLockedUntilMillis() {
        return lockedUntilMillis;
    }

    public void setLockedUntilMillis(long lockedUntilMillis) {
        this.lockedUntilMillis = lockedUntilMillis;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public boolean isLocked(long nowMillis) {
        return lockedUntilMillis > nowMillis;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email == null ? "" : email;
    }

    public abstract String getHomePath();
}
