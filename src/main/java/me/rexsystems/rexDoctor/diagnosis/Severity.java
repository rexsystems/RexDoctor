package me.rexsystems.rexDoctor.diagnosis;

/**
 * How bad a finding is, worst first. The order is used for sorting.
 */
public enum Severity {
    CRITICAL("Critical", "critical", 25, 100),
    WARNING("Warning", "warning", 8, 48),
    TIP("Tip", "tip", 2, 12),
    INFO("Good to know", "info", 0, 0);

    private final String label;
    private final String key;
    private final int cost;
    private final int maxCost;

    Severity(String label, String key, int cost, int maxCost) {
        this.label = label;
        this.key = key;
        this.cost = cost;
        this.maxCost = maxCost;
    }

    public String label() {
        return label;
    }

    public String key() {
        return key;
    }

    /**
     * Health points lost per finding of this severity.
     */
    int cost() {
        return cost;
    }

    /**
     * The most health points all findings of this severity can take together.
     */
    int maxCost() {
        return maxCost;
    }
}
