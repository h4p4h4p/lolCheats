package com.twocrit.module;

public enum Category {

    COMBAT("Combat"),
    EXPLOITS("Exploits"),
    MOVEMENT("Movement"),
    PLAYER("Player"),
    VISUALS("Visuals"),
    FRIENDS("Friends"),
    CONFIGURATIONS("Configurations");

    private final String name;

    Category(String name) {
        this.name = name;
    }

    public String getName() {
        return name;
    }
}