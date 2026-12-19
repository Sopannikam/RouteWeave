package weave.auth;

import jakarta.persistence.*;

@Entity
@Table(name="account")
public class Account {
    @Id @Column(length=254) private String email;
    @Column(name="password_hash",nullable=false,length=100) private String passwordHash;

    protected Account() {}
    public Account(String email,String passwordHash) {
        this.email=email; this.passwordHash=passwordHash;
    }
    public String getEmail() { return email; }
    public String getPasswordHash() { return passwordHash; }
}
