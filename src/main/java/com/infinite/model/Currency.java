package com.infinite.model;

import java.util.Locale;

/** Every spendable resource in the game. CASH lives in its own field; the rest live in the currency map. */
public enum Currency {
    CASH("Cash", "<#5CFF9D>", "$"),
    ENERGY_CORES("Energy Cores", "<#4FD8FF>", "⚡"),
    RESEARCH_POINTS("Research Points", "<#B98CFF>", "✎"),
    QUANTUM_SHARDS("Quantum Shards", "<#FF6BE6>", "◆"),
    COSMIC_ESSENCE("Cosmic Essence", "<#FFD45C>", "✦"),
    DARK_MATTER("Dark Matter", "<#8A7BFF>", "●"),
    // Production Network resources (network.yml)
    ORE("Raw Ore", "<#C8A27A>", "⛏"),
    CRYSTAL("Crystal", "<#7FE8FF>", "❖"),
    ALLOY("Alloy", "<#B8C4D6>", "▣"),
    COMPONENTS("Components", "<#FFB86B>", "⚙"),
    ENERGY_CELLS("Energy Cells", "<#FFE45C>", "▮"),
    // Quantum Laboratory (laboratory.yml)
    QUANTUM_PARTICLES("Quantum Particles", "<#C79CFF>", "◇"),
    // Dimensional Production (dimensions.yml)
    COSMIC_ENERGY("Cosmic Energy", "<#FF9CF5>", "✺"),
    EXOTIC_MATTER("Exotic Matter", "<#9CFFE0>", "⬢");

    public final String display;
    public final String color;
    public final String symbol;

    Currency(String display, String color, String symbol) {
        this.display = display;
        this.color = color;
        this.symbol = symbol;
    }

    public static Currency parse(String s) {
        String t = s.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (t) {
            case "MONEY", "$" -> CASH;
            case "CORES", "CORE", "ENERGY", "EC" -> ENERGY_CORES;
            case "RP", "RESEARCH" -> RESEARCH_POINTS;
            case "SHARDS", "QS", "QUANTUM" -> QUANTUM_SHARDS;
            case "ESSENCE", "CE", "COSMIC" -> COSMIC_ESSENCE;
            case "DM" -> DARK_MATTER;
            case "CELLS", "CELL" -> ENERGY_CELLS;
            case "COMPONENT" -> COMPONENTS;
            case "PARTICLES", "QP" -> QUANTUM_PARTICLES;
            case "EXOTIC" -> EXOTIC_MATTER;
            default -> Currency.valueOf(t);
        };
    }
}
