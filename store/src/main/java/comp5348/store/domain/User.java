package comp5348.store.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    /** BCrypt hash; the plain password is never stored. */
    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(nullable = false)
    private String email;

    /** The customer's account number at the Bank service (e.g. CUST-001). Store never stores balances. */
    @Column(name = "bank_account_number", nullable = false, length = 30)
    private String bankAccountNumber;

    protected User() {
    }

    public User(String username, String passwordHash, String email, String bankAccountNumber) {
        this.username = username;
        this.passwordHash = passwordHash;
        this.email = email;
        this.bankAccountNumber = bankAccountNumber;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getEmail() { return email; }
    public String getBankAccountNumber() { return bankAccountNumber; }
}
