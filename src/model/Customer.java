package model;

/**
 * Represents a Customer user and their profile details.
 */
public class Customer extends User {
    private String name;
    private String address;
    private String phone;

    public Customer(String id, String salt, String passwordHash,
                    int failedAttempts, long lockedUntilMillis, boolean active) {
        super(id, "CUSTOMER", salt, passwordHash, failedAttempts, lockedUntilMillis, active, "");
    }

    public Customer(String id, String salt, String passwordHash,
                    int failedAttempts, long lockedUntilMillis, boolean active, String email) {
        super(id, "CUSTOMER", salt, passwordHash, failedAttempts, lockedUntilMillis, active, email);
    }

    public Customer(String consumerNumber, String name, String address, String phone) {
        super(consumerNumber, "CUSTOMER", "", "", 0, 0L, true);
        this.name = name;
        this.address = address;
        this.phone = phone;
    }

    public String getConsumerNumber() {
        return getId();
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    @Override
    public String getHomePath() {
        return "/customer";
    }
}
