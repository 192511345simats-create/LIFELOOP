package com.lifeloop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "lifeloop.security")
public class SecurityProperties {

    private String sessionCookieName = "LIFELOOP_SESSION";
    private boolean sessionCookieSecure = false;
    private long sessionTtlHours = 24;
    private long rememberMeTtlDays = 30;
    private int maxFailedLogins = 5;
    private long lockoutMinutes = 15;
    private int rateLimitPerMinute = 30;
    private boolean exposeDevTokens = false;

    public String getSessionCookieName() { return sessionCookieName; }
    public void setSessionCookieName(String sessionCookieName) { this.sessionCookieName = sessionCookieName; }
    public boolean isSessionCookieSecure() { return sessionCookieSecure; }
    public void setSessionCookieSecure(boolean sessionCookieSecure) { this.sessionCookieSecure = sessionCookieSecure; }
    public long getSessionTtlHours() { return sessionTtlHours; }
    public void setSessionTtlHours(long sessionTtlHours) { this.sessionTtlHours = sessionTtlHours; }
    public long getRememberMeTtlDays() { return rememberMeTtlDays; }
    public void setRememberMeTtlDays(long rememberMeTtlDays) { this.rememberMeTtlDays = rememberMeTtlDays; }
    public int getMaxFailedLogins() { return maxFailedLogins; }
    public void setMaxFailedLogins(int maxFailedLogins) { this.maxFailedLogins = maxFailedLogins; }
    public long getLockoutMinutes() { return lockoutMinutes; }
    public void setLockoutMinutes(long lockoutMinutes) { this.lockoutMinutes = lockoutMinutes; }
    public int getRateLimitPerMinute() { return rateLimitPerMinute; }
    public void setRateLimitPerMinute(int rateLimitPerMinute) { this.rateLimitPerMinute = rateLimitPerMinute; }
    public boolean isExposeDevTokens() { return exposeDevTokens; }
    public void setExposeDevTokens(boolean exposeDevTokens) { this.exposeDevTokens = exposeDevTokens; }
}
