package me.rexsystems.rexDoctor.diagnosis;

public enum Category {
    LAG("Lag"),
    CRASH("Crash"),
    ERRORS("Errors"),
    PLUGINS("Plugins"),
    WORLD("World"),
    SETTINGS("Settings"),
    HARDWARE("Machine"),
    SECURITY("Security");

    private final String label;

    Category(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
