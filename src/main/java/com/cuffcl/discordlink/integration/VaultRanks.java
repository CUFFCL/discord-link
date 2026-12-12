package com.cuffcl.discordlink.integration;

import java.lang.reflect.Method;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;

/**
 * A player's primary group from Vault's permission service, for {@code /profile}. Reached by reflection so the
 * plugin needs no Vault dependency at build time.
 */
public final class VaultRanks {

    private final Object provider;
    private final Method primaryGroup;

    public VaultRanks() {
        Object found = null;
        Method method = null;
        if (Bukkit.getPluginManager().isPluginEnabled("Vault")) {
            try {
                Class<?> permission = Class.forName("net.milkbowl.vault.permission.Permission");
                RegisteredServiceProvider<?> registration = Bukkit.getServicesManager().getRegistration(permission);
                if (registration != null) {
                    found = registration.getProvider();
                    method = permission.getMethod("getPrimaryGroup", Player.class);
                }
            } catch (ReflectiveOperationException | LinkageError e) {
                found = null;
            }
        }
        this.provider = found;
        this.primaryGroup = method;
    }

    public boolean available() {
        return provider != null;
    }

    public Optional<String> primaryGroup(Player player) {
        if (provider == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable((String) primaryGroup.invoke(provider, player)).filter(g -> !g.isBlank());
        } catch (ReflectiveOperationException | ClassCastException e) {
            return Optional.empty();
        }
    }
}
