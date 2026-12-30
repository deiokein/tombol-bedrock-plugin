package id.tombolbedrock;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.geysermc.cumulus.form.CustomForm;
import org.geysermc.cumulus.form.SimpleForm;
import org.geysermc.floodgate.api.FloodgateApi;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class TombolBedrock extends JavaPlugin implements Listener {

    private NamespacedKey itemKey;
    private NamespacedKey slotKey;
    private NamespacedKey orderKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "menu");
        slotKey = new NamespacedKey(this, "slot");
        orderKey = new NamespacedKey(this, "urutan");
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("tombolbedrock.reload")) {
                sender.sendMessage("Anda tidak punya izin.");
                return true;
            }
            reloadConfig();
            Bukkit.getOnlinePlayers().stream().filter(this::isBedrock).forEach(this::giveItem);
            sender.sendMessage("TombolBedrock dimuat ulang.");
            return true;
        }
        if (sender instanceof Player player && isBedrock(player)) {
            giveItem(player);
            openMenu(player);
        } else {
            sender.sendMessage("Menu ini khusus pemain Bedrock.");
        }
        return true;
    }

    private boolean isBedrock(Player player) {
        return FloodgateApi.getInstance().isFloodgatePlayer(player.getUniqueId());
    }

    // ---------- Menu ----------

    /** Urutan milik pemain; tombol baru di config ditambahkan di akhir. */
    private List<String> orderOf(Player player) {
        ConfigurationSection section = getConfig().getConfigurationSection("tombol");
        if (section == null) return new ArrayList<>();
        Set<String> all = section.getKeys(false);
        Set<String> result = new LinkedHashSet<>();
        String saved = player.getPersistentDataContainer().get(orderKey, PersistentDataType.STRING);
        if (saved != null) {
            for (String id : saved.split(",")) {
                if (all.contains(id)) result.add(id);
            }
        }
        result.addAll(all);
        return new ArrayList<>(result);
    }

    private boolean allowed(Player player, String id) {
        String permission = getConfig().getString("tombol." + id + ".izin", "");
        return permission.isEmpty() || player.hasPermission(permission);
    }

    private String nameOf(String id) {
        return getConfig().getString("tombol." + id + ".nama", id);
    }

    private void openMenu(Player player) {
        List<String> ids = orderOf(player).stream().filter(id -> allowed(player, id)).toList();
        SimpleForm.Builder form = SimpleForm.builder().title("Menu Tombol");
        ids.forEach(id -> form.button(nameOf(id)));
        form.button("Atur Penempatan");
        form.validResultHandler(response -> {
            int clicked = response.clickedButtonId();
            sync(player, () -> {
                if (clicked == ids.size()) {
                    openSettings(player);
                    return;
                }
                String id = ids.get(clicked);
                if (!allowed(player, id)) return;
                String cmd = getConfig().getString("tombol." + id + ".perintah", "");
                if (!cmd.isEmpty()) player.performCommand(cmd);
            });
        });
        FloodgateApi.getInstance().sendForm(player.getUniqueId(), form.build());
    }

    private void openSettings(Player player) {
        List<String> order = orderOf(player);
        List<String> ids = order.stream().filter(id -> allowed(player, id)).toList();

        List<String> slots = new ArrayList<>();
        for (int i = 1; i <= 9; i++) slots.add("Slot " + i);

        CustomForm.Builder form = CustomForm.builder()
                .title("Atur Penempatan")
                .dropdown("Posisi item menu di hotbar", slots, slotOf(player));

        if (!ids.isEmpty()) {
            List<String> names = new ArrayList<>();
            names.add("(tidak ada)");
            ids.forEach(id -> names.add(nameOf(id)));
            List<String> positions = new ArrayList<>();
            for (int i = 1; i <= ids.size(); i++) positions.add("Urutan " + i);
            form.dropdown("Tombol yang dipindah", names, 0);
            form.dropdown("Pindahkan ke", positions, 0);
        }

        form.validResultHandler(response -> {
            int slot = response.asDropdown(0);
            int chosen = ids.isEmpty() ? 0 : response.asDropdown(1);
            int target = ids.isEmpty() ? 0 : response.asDropdown(2);
            sync(player, () -> {
                player.getPersistentDataContainer().set(slotKey, PersistentDataType.INTEGER, slot);
                if (chosen > 0) {
                    List<String> visible = new ArrayList<>(ids);
                    String moved = visible.remove(chosen - 1);
                    visible.add(target, moved);
                    // tombol yang tidak diizinkan tetap disimpan di belakang
                    Set<String> saved = new LinkedHashSet<>(visible);
                    saved.addAll(order);
                    player.getPersistentDataContainer()
                            .set(orderKey, PersistentDataType.STRING, String.join(",", saved));
                }
                giveItem(player);
                openMenu(player);
            });
        });
        FloodgateApi.getInstance().sendForm(player.getUniqueId(), form.build());
    }

    /** Balasan form datang di luar thread utama, jadi dipindahkan dulu. */
    private void sync(Player player, Runnable task) {
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.isOnline()) task.run();
        });
    }

    // ---------- Item menu ----------

    private int slotOf(Player player) {
        int fallback = getConfig().getInt("item.slot-default", 9) - 1;
        int slot = player.getPersistentDataContainer()
                .getOrDefault(slotKey, PersistentDataType.INTEGER, fallback);
        return Math.max(0, Math.min(8, slot));
    }

    private boolean isMenu(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    private ItemStack createItem() {
        Material material = Material.matchMaterial(getConfig().getString("item.material", "COMPASS"));
        if (material == null || !material.isItem() || material.isAir()) material = Material.COMPASS;
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(getConfig().getString("item.nama", "Menu Tombol")));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void giveItem(Player player) {
        PlayerInventory inventory = player.getInventory();
        ItemStack[] contents = inventory.getContents();
        for (int i = 0; i < contents.length; i++) {
            if (isMenu(contents[i])) inventory.setItem(i, null);
        }
        int slot = slotOf(player);
        ItemStack occupant = inventory.getItem(slot);
        if (occupant != null && !occupant.getType().isAir()) {
            int empty = inventory.firstEmpty();
            if (empty == -1) {
                player.sendMessage("Inventaris penuh. Kosongkan satu slot lalu ketik /tombol.");
                return;
            }
            inventory.setItem(empty, occupant);
        }
        inventory.setItem(slot, createItem());
    }

    // ---------- Event ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (isBedrock(event.getPlayer())) giveItem(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (isBedrock(player)) sync(player, () -> giveItem(player));
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL || !isMenu(event.getItem())) return;
        event.setCancelled(true);
        boolean use = event.getAction() == Action.RIGHT_CLICK_AIR
                || event.getAction() == Action.RIGHT_CLICK_BLOCK;
        if (use && isBedrock(event.getPlayer())) openMenu(event.getPlayer());
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (isMenu(event.getPlayer().getInventory().getItem(event.getHand()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (isMenu(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (isMenu(event.getMainHandItem()) || isMenu(event.getOffHandItem())) event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        boolean hit = isMenu(event.getCurrentItem()) || isMenu(event.getCursor());
        if (event.getClick() == ClickType.NUMBER_KEY) {
            hit |= isMenu(player.getInventory().getItem(event.getHotbarButton()));
        }
        if (event.getClick() == ClickType.SWAP_OFFHAND) {
            hit |= isMenu(player.getInventory().getItemInOffHand());
        }
        if (hit) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isMenu);
    }
}
