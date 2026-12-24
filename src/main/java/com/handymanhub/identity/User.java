package com.handymanhub.identity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

@Entity
@Table(name = "users")
public class User implements UserDetails {

    public enum Role { CUSTOMER, WORKER, MENTOR, ASSESSOR, ADMIN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    // Null for staff who log in by phone; the database requires one of the two,
    // except after a withdrawal.
    @Column(unique = true, length = 150)
    private String email;

    @Column(unique = true, length = 10)
    private String phone;

    @Column(name = "pin_hash", length = 100)
    private String pinHash;

    @Column(name = "failed_logins", nullable = false)
    private int failedLogins;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(nullable = false, length = 255)
    private String password;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role = Role.CUSTOMER;

    // Set when the person withdrew and their contact details were erased.
    @Column(name = "withdrawn_at")
    private Instant withdrawnAt;

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public User() {}

    // ── UserDetails interface methods ─────────────────────────────
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }

    @Override
    public String getUsername() {
        // Email is the username for password login. Phone-only accounts have none,
        // and UserDetails does not allow null.
        return email != null ? email : phone;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public boolean isAccountNonExpired()     { return true; }

    @Override
    public boolean isAccountNonLocked()      { return true; }

    @Override
    public boolean isCredentialsNonExpired() { return true; }

    @Override
    public boolean isEnabled()               { return true; }

    // ── Getters and Setters ───────────────────────────────────────
    public Long getId()                    { return id; }
    public void setId(Long id)             { this.id = id; }

    public String getName()                { return name; }
    public void setName(String name)       { this.name = name; }

    public String getEmail()               { return email; }
    public void setEmail(String email)     { this.email = email; }


    public String getPhone()               { return phone; }
    public void setPhone(String phone)     { this.phone = phone; }

    public String getPinHash()             { return pinHash; }
    public void setPinHash(String pinHash) { this.pinHash = pinHash; }

    // Written only by UserRepository's atomic updates, so there are no setters.
    public int getFailedLogins()           { return failedLogins; }
    public Instant getLockedUntil()        { return lockedUntil; }

    public void setPassword(String password){ this.password = password; }

    public Role getRole()                  { return role; }
    public void setRole(Role role)         { this.role = role; }

    public LocalDateTime getCreatedAt()    { return createdAt; }

    public Instant getWithdrawnAt()        { return withdrawnAt; }

    /** Leaves nothing that names or reaches the person, and no way to log in. */
    void eraseContactDetails(String unusablePassword, Instant at) {
        this.name = "Withdrawn participant";
        this.email = null;
        this.phone = null;
        this.pinHash = null;
        this.password = unusablePassword;
        this.withdrawnAt = at;
    }

    public static Builder builder()        { return new Builder(); }

    public static class Builder {
        private String name, email, password;
        private Role role = Role.CUSTOMER;

        public Builder name(String v)      { this.name = v; return this; }
        public Builder email(String v)     { this.email = v; return this; }
        public Builder password(String v)  { this.password = v; return this; }
        public Builder role(Role v)        { this.role = v; return this; }

        public User build() {
            User u = new User();
            u.name = this.name;
            u.email = this.email;
            u.password = this.password;
            u.role = this.role;
            return u;
        }
    }
}