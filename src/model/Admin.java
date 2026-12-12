package model;

/**
 * Represents an Administrator user.
 */
public class Admin extends User {

    public Admin(String id, String salt, String passwordHash,
                 int failedAttempts, long lockedUntilMillis, boolean active) {
        super(id, "ADMIN", salt, passwordHash, failedAttempts, lockedUntilMillis, active, "");
    }

    public Admin(String id, String salt, String passwordHash,
                 int failedAttempts, long lockedUntilMillis, boolean active, String email) {
        super(id, "ADMIN", salt, passwordHash, failedAttempts, lockedUntilMillis, active, email);
    }

    @Override
    public String getHomePath() {
        return "/admin";
    }
}
