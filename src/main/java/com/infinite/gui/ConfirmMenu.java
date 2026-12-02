package com.infinite.gui;

import com.infinite.Infinite;
import org.bukkit.entity.Player;

import java.util.List;

/** Generic yes/no confirmation. */
public final class ConfirmMenu extends Menu {
    private final String heading;
    private final List<String> details;
    private final Runnable onConfirm;
    private final Runnable onCancel;

    public ConfirmMenu(Infinite plugin, Player player, String heading, List<String> details, Runnable onConfirm, Runnable onCancel) {
        super(plugin, player);
        this.heading = heading;
        this.details = details;
        this.onConfirm = onConfirm;
        this.onCancel = onCancel;
    }

    @Override protected String title() { return "<dark_gray>» <#FF5C5C><bold>Confirm"; }
    @Override protected int rows() { return 3; }
    @Override public boolean live() { return false; }

    @Override
    protected void draw() {
        set(13, ItemBuilder.of("PAPER").name(heading).lore(details).build());
        for (int slot : new int[]{10, 11}) set(slot, ItemBuilder.of("LIME_CONCRETE").name(Fmt.GOOD + "<bold>CONFIRM").lore(details).build(), c -> {
            player.closeInventory();
            onConfirm.run();
        });
        for (int slot : new int[]{15, 16}) set(slot, ItemBuilder.of("RED_CONCRETE").name(Fmt.BAD + "<bold>CANCEL").build(), c -> onCancel.run());
    }
}
