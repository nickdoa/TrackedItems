package com.trackeditems.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.Locale;
import java.util.Objects;

public record StorageSettings(Backend type, boolean importYaml, int syncSeconds, String host, int port,
                              String database, String prefix, String username, String password, String sslMode) {
    public enum Backend { YAML, SQLITE, MYSQL }

    public StorageSettings {
        if (prefix == null || !prefix.matches("[a-zA-Z_][a-zA-Z0-9_]{0,39}")) {
            throw new IllegalArgumentException("Use letters, digits and underscores for the MySQL table prefix.");
        }
    }

    static StorageSettings read(YamlConfiguration yaml) throws InvalidConfigurationException {
        Backend type;
        try {
            type = Backend.valueOf(yaml.getString("storage.type", "yaml").toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new InvalidConfigurationException("In integrations.yml, choose yaml, sqlite or mysql for storage.type.");
        }
        String path = "storage.mysql.";
        int seconds = yaml.getInt("storage.sync-seconds", 3);
        String host = yaml.getString(path + "host", "localhost");
        int port = yaml.getInt(path + "port", 3306);
        String database = yaml.getString(path + "database", "minecraft");
        String prefix = yaml.getString(path + "prefix", "trackeditems_");
        String ssl = yaml.getString(path + "ssl-mode", "VERIFY_IDENTITY").toUpperCase(Locale.ROOT);
        if (seconds < 1 || seconds > 300) {
            throw new InvalidConfigurationException("Set storage.sync-seconds in integrations.yml between 1 and 300.");
        }
        if (!host.matches("[A-Za-z0-9_.-]+|\\[[0-9A-Fa-f:]+]") || port < 1 || port > 65535
                || !database.matches("[A-Za-z0-9_-]+") || !prefix.matches("[a-zA-Z_][a-zA-Z0-9_]{0,39}")
                || !ssl.matches("VERIFY_IDENTITY|VERIFY_CA|REQUIRED")) {
            throw new InvalidConfigurationException("Check storage.mysql in integrations.yml. Use a hostname, port, "
                    + "database, simple table prefix and VERIFY_IDENTITY, VERIFY_CA or REQUIRED for ssl-mode.");
        }
        return new StorageSettings(type, yaml.getBoolean("storage.import-yaml"), seconds, host, port, database,
                prefix, yaml.getString(path + "username", ""), Objects.requireNonNullElse(
                System.getenv("TRACKEDITEMS_MYSQL_PASSWORD"), yaml.getString(path + "password", "")), ssl);
    }

    @Override public String toString() { return "StorageSettings[" + type + "]"; }
}
