package de.ryze;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class RyzeKits extends JavaPlugin implements Listener {
    private YamlConfiguration data;

    /** Auswahlmenue (editing == null) oder Editor eines Kits. */
    private static final class Menu implements InventoryHolder {
        Inventory inv;
        String editing;
        final List<String> names = new ArrayList<>();
        @Override public Inventory getInventory() { return inv; }
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        data = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "data.yml"));
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu) p.closeInventory();
    }

    private void save() {
        try { data.save(new File(getDataFolder(), "data.yml")); }
        catch (IOException e) { getLogger().severe("data.yml nicht gespeichert: " + e); }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (!(sender instanceof Player p)) return true;
        if (a.length == 0) { menu(p); return true; }
        if (!p.hasPermission("ryze.kits.admin")) { p.sendMessage("§cKeine Rechte."); return true; }
        String name = a.length == 2 ? a[1].toLowerCase(Locale.ROOT) : "";
        if (!name.matches("[a-z0-9_-]{1,20}")) return help(p);
        boolean exists = data.contains("kits." + name);
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "create" -> {
                if (exists) p.sendMessage("§cDieses Kit gibt es schon. Nutze /kit edit " + name);
                else if (kits().size() >= 54) p.sendMessage("§cMaximal 54 Kits.");
                else edit(p, name);
            }
            case "edit" -> { if (exists) edit(p, name); else p.sendMessage("§cKit nicht gefunden."); }
            case "delete" -> {
                if (editorOpen(name)) p.sendMessage("§cDas Kit wird gerade bearbeitet.");
                else { data.set("kits." + name, null); save(); p.sendMessage("§aKit gelöscht."); }
            }
            default -> help(p);
        }
        return true;
    }

    private boolean help(Player p) {
        p.sendMessage("§e/kit create <name>\n§e/kit edit <name>\n§e/kit delete <name>");
        return true;
    }

    private Set<String> kits() {
        var s = data.getConfigurationSection("kits");
        return s == null ? Set.of() : s.getKeys(false);
    }

    private List<ItemStack> items(String name) {
        List<ItemStack> out = new ArrayList<>();
        for (Object o : data.getList("kits." + name, List.of()))
            if (o instanceof ItemStack s) out.add(s.clone());
        return out;
    }

    private boolean editorOpen(String name) {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Menu m && name.equals(m.editing))
                return true;
        return false;
    }

    private void edit(Player p, String name) {
        if (editorOpen(name)) { p.sendMessage("§cDas Kit wird gerade bearbeitet."); return; }
        Menu m = new Menu();
        m.editing = name;
        m.inv = Bukkit.createInventory(m, 54, "§8Kit: " + name + " (schließen = speichern)");
        List<ItemStack> items = items(name);
        for (int i = 0; i < Math.min(54, items.size()); i++) m.inv.setItem(i, items.get(i));
        p.openInventory(m.inv);
    }

    private void menu(Player p) {
        Menu m = new Menu();
        m.inv = Bukkit.createInventory(m, 54, "§8Kits");
        for (String name : kits()) {
            if (m.names.size() >= 54) break;
            List<ItemStack> items = items(name);
            ItemStack icon = new ItemStack(items.isEmpty() ? Material.CHEST : items.get(0).getType());
            ItemMeta meta = icon.getItemMeta();
            meta.setDisplayName("§a§l" + name);
            long wait = remaining(p, name);
            meta.setLore(List.of(wait > 0 ? "§cWieder in " + wait / 60 + "m " + wait % 60 + "s" : "§eKlick zum Einlösen"));
            icon.setItemMeta(meta);
            m.inv.setItem(m.names.size(), icon);
            m.names.add(name);
        }
        p.openInventory(m.inv);
    }

    /** Restlicher Cooldown in Sekunden. */
    private long remaining(Player p, String name) {
        long last = data.getLong("used." + p.getUniqueId() + "." + name);
        long end = last + getConfig().getLong("cooldown-minuten", 30) * 60_000;
        return Math.max(0, (end - System.currentTimeMillis() + 999) / 1000);
    }

    private void claim(Player p, String name) {
        List<ItemStack> items = items(name);
        if (items.isEmpty()) { p.sendMessage("§cDieses Kit ist leer."); return; }
        long wait = remaining(p, name);
        if (wait > 0) { p.sendMessage("§cWarte noch " + wait / 60 + "m " + wait % 60 + "s."); return; }
        data.set("used." + p.getUniqueId() + "." + name, System.currentTimeMillis());
        save();
        for (ItemStack s : items)
            p.getInventory().addItem(s).values().forEach(r -> p.getWorld().dropItem(p.getLocation(), r));
        p.sendMessage("§aKit " + name + " erhalten.");
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m) || m.editing != null) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= m.names.size() || e.getClick() == ClickType.DOUBLE_CLICK) return;
        Player p = (Player) e.getWhoClicked();
        Bukkit.getScheduler().runTask(this, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != m) return;
            p.closeInventory();
            claim(p, m.names.get(slot));
        });
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu m && m.editing == null) e.setCancelled(true);
    }

    @EventHandler
    public void close(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m) || m.editing == null) return;
        List<ItemStack> items = new ArrayList<>();
        for (ItemStack s : e.getInventory().getContents()) if (s != null) items.add(s.clone());
        data.set("kits." + m.editing, items);
        save();
        e.getPlayer().sendMessage("§aKit " + m.editing + " gespeichert.");
    }
}
