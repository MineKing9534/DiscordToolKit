package de.mineking.discord.test.localization.fixtures;

/** Java platform values are checked when their generated accessor is invoked. */
public class JavaProfile {
    private final boolean active = true;
    private final String name = null;
    private final String URL = "https://example.invalid";

    public boolean isActive() {
        return active;
    }

    public String getURL() {
        return URL;
    }

    public String getName() {
        return name;
    }
}
