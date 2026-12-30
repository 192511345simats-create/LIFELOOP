package com.lifeloop.entity;

import com.lifeloop.enums.VaultCategory;
import jakarta.persistence.*;

/**
 * Stores encrypted credential fields using AES-256-GCM with unique random nonces per field.
 * Only non-sensitive metadata (serviceName, appName, category, passwordStrength, timestamps)
 * is stored in plaintext for list/search operations.
 */
@Entity
@Table(name = "vault_credentials")
public class VaultCredential extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "service_name", nullable = false, length = 150)
    private String serviceName;

    @Column(name = "app_name", length = 150)
    private String appName;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 40)
    private VaultCategory category = VaultCategory.GENERAL;

    @Column(name = "username_ciphertext", columnDefinition = "TEXT")
    private String usernameCiphertext;

    @Column(name = "username_nonce", length = 64)
    private String usernameNonce;

    @Column(name = "email_ciphertext", columnDefinition = "TEXT")
    private String emailCiphertext;

    @Column(name = "email_nonce", length = 64)
    private String emailNonce;

    @Column(name = "url_ciphertext", columnDefinition = "TEXT")
    private String urlCiphertext;

    @Column(name = "url_nonce", length = 64)
    private String urlNonce;

    @Column(name = "password_ciphertext", nullable = false, columnDefinition = "TEXT")
    private String passwordCiphertext;

    @Column(name = "password_nonce", nullable = false, length = 64)
    private String passwordNonce;

    @Column(name = "notes_ciphertext", columnDefinition = "TEXT")
    private String notesCiphertext;

    @Column(name = "notes_nonce", length = 64)
    private String notesNonce;

    @Column(name = "username_fingerprint", length = 64)
    private String usernameFingerprint;

    @Column(name = "password_fingerprint", nullable = false, length = 64)
    private String passwordFingerprint;

    @Column(name = "password_strength", nullable = false)
    private int passwordStrength;

    public Long getId() { return id; }
    public User getOwner() { return owner; }
    public void setOwner(User owner) { this.owner = owner; }
    public String getServiceName() { return serviceName; }
    public void setServiceName(String serviceName) { this.serviceName = serviceName; }
    public String getAppName() { return appName; }
    public void setAppName(String appName) { this.appName = appName; }
    public VaultCategory getCategory() { return category; }
    public void setCategory(VaultCategory category) { this.category = category; }
    public String getUsernameCiphertext() { return usernameCiphertext; }
    public void setUsernameCiphertext(String usernameCiphertext) { this.usernameCiphertext = usernameCiphertext; }
    public String getUsernameNonce() { return usernameNonce; }
    public void setUsernameNonce(String usernameNonce) { this.usernameNonce = usernameNonce; }
    public String getEmailCiphertext() { return emailCiphertext; }
    public void setEmailCiphertext(String emailCiphertext) { this.emailCiphertext = emailCiphertext; }
    public String getEmailNonce() { return emailNonce; }
    public void setEmailNonce(String emailNonce) { this.emailNonce = emailNonce; }
    public String getUrlCiphertext() { return urlCiphertext; }
    public void setUrlCiphertext(String urlCiphertext) { this.urlCiphertext = urlCiphertext; }
    public String getUrlNonce() { return urlNonce; }
    public void setUrlNonce(String urlNonce) { this.urlNonce = urlNonce; }
    public String getPasswordCiphertext() { return passwordCiphertext; }
    public void setPasswordCiphertext(String passwordCiphertext) { this.passwordCiphertext = passwordCiphertext; }
    public String getPasswordNonce() { return passwordNonce; }
    public void setPasswordNonce(String passwordNonce) { this.passwordNonce = passwordNonce; }
    public String getNotesCiphertext() { return notesCiphertext; }
    public void setNotesCiphertext(String notesCiphertext) { this.notesCiphertext = notesCiphertext; }
    public String getNotesNonce() { return notesNonce; }
    public void setNotesNonce(String notesNonce) { this.notesNonce = notesNonce; }
    public String getUsernameFingerprint() { return usernameFingerprint; }
    public void setUsernameFingerprint(String usernameFingerprint) { this.usernameFingerprint = usernameFingerprint; }
    public String getPasswordFingerprint() { return passwordFingerprint; }
    public void setPasswordFingerprint(String passwordFingerprint) { this.passwordFingerprint = passwordFingerprint; }
    public int getPasswordStrength() { return passwordStrength; }
    public void setPasswordStrength(int passwordStrength) { this.passwordStrength = passwordStrength; }
}
