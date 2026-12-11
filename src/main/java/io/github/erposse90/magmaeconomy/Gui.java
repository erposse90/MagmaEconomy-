package io.github.erposse90.magmaeconomy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Chest-style GUI plumbing shared by auth, bank and the /magma hub.
 *
 * Every GUI inventory has a MagmaGui holder, so click/drag protection can
 * recognise our inventories reliably (titles can be edited/translated and
 * must never be used for that). Buttons are slot -> action-id pairs stored
 * in the holder; managers interpret the action ids.
 *
 * Materials are resolved by name with fallbacks, using only names that
 * exist on both 1.12.2 and 1.16.5.
 */
public final class Gui {

    private Gui() {
    }

    /** Inventory holder carrying the GUI kind and its button actions. */
    public static class MagmaGui implements InventoryHolder {
        private final String kind;
        private final Map<Integer, String> actions = new HashMap<Integer, String>();
        private Inventory inventory;

        public MagmaGui(String kind) {
            this.kind = kind;
        }

        public String kind() {
            return kind;
        }

        public void setAction(int slot, String action) {
            actions.put(slot, action);
        }

        public String actionAt(int slot) {
            return actions.get(slot);
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** Creates a GUI inventory of the given size (multiple of 9). */
    public static Inventory create(MagmaGui holder, int size, String title) {
        Inventory inventory = Bukkit.createInventory(holder, size, title);
        holder.inventory = inventory;
        return inventory;
    }

    /** True if the inventory is one of ours. */
    public static boolean isOurs(Inventory inventory) {
        return inventory != null && inventory.getHolder() instanceof MagmaGui;
    }

    public static MagmaGui holderOf(Inventory inventory) {
        return isOurs(inventory) ? (MagmaGui) inventory.getHolder() : null;
    }

    /** Material by legacy-safe name, with a harmless fallback. */
    public static Material material(String name) {
        Material material = Material.getMaterial(name);
        if (material == null) {
            material = Material.getMaterial("PAPER");
        }
        return material == null ? Material.AIR : material;
    }

    /** A named button/info item. Lore lines may contain \n separators. */
    public static ItemStack item(String materialName, String name, String... lore) {
        ItemStack stack = new ItemStack(material(materialName));
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            List<String> lines = new ArrayList<String>();
            for (String entry : lore) {
                if (entry == null || entry.isEmpty()) {
                    continue;
                }
                for (String line : entry.split("\n")) {
                    lines.add(line);
                }
            }
            if (!lines.isEmpty()) {
                meta.setLore(lines);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Fills empty slots with a neutral pane so the GUI reads as one panel. */
    public static void fill(Inventory inventory) {
        ItemStack pane = item("GLASS_PANE", " ");
        if (pane.getType() == Material.AIR || pane.getType() == material("PAPER")) {
            pane = item("STONE", " ");
        }
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (inventory.getItem(slot) == null) {
                inventory.setItem(slot, pane.clone());
            }
        }
    }

    public static void open(Player player, Inventory inventory) {
        player.openInventory(inventory);
    }
}
