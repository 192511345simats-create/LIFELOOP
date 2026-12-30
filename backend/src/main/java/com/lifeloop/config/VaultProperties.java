package com.lifeloop.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "lifeloop.vault")
public class VaultProperties {

    private String masterPepper = "";
    private long unlockTtlMinutes = 5;
    private int maxFailedUnlocks = 5;
    private long lockoutMinutes = 15;
    private int kdfMemoryKb = 19456;
    private int kdfIterations = 2;
    private int kdfParallelism = 1;

    public String getMasterPepper() { return masterPepper; }
    public void setMasterPepper(String masterPepper) { this.masterPepper = masterPepper; }
    public long getUnlockTtlMinutes() { return unlockTtlMinutes; }
    public void setUnlockTtlMinutes(long unlockTtlMinutes) { this.unlockTtlMinutes = unlockTtlMinutes; }
    public int getMaxFailedUnlocks() { return maxFailedUnlocks; }
    public void setMaxFailedUnlocks(int maxFailedUnlocks) { this.maxFailedUnlocks = maxFailedUnlocks; }
    public long getLockoutMinutes() { return lockoutMinutes; }
    public void setLockoutMinutes(long lockoutMinutes) { this.lockoutMinutes = lockoutMinutes; }
    public int getKdfMemoryKb() { return kdfMemoryKb; }
    public void setKdfMemoryKb(int kdfMemoryKb) { this.kdfMemoryKb = kdfMemoryKb; }
    public int getKdfIterations() { return kdfIterations; }
    public void setKdfIterations(int kdfIterations) { this.kdfIterations = kdfIterations; }
    public int getKdfParallelism() { return kdfParallelism; }
    public void setKdfParallelism(int kdfParallelism) { this.kdfParallelism = kdfParallelism; }
}
