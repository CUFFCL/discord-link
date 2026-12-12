package com.cuffcl.discordlink.minecraft;

import com.cuffcl.discordlink.DiscordLinkPlugin;
import com.cuffcl.discordlink.config.Messages;
import com.cuffcl.discordlink.link.LinkCode;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * A read-only chest menu showing the player's link code. Inventory items cannot write to the clipboard, so clicking
 * the code opens a book (and sends a chat line) with a click-to-copy component.
 */
public final class LinkMenu implements InventoryHolder {

    private static final int CODE_SLOT = 11;
    private static final int INVITE_SLOT = 13;
    private static final int HELP_SLOT = 15;

    private final LinkCode code;
    private final Inventory inventory;

    private LinkMenu(LinkCode code, Component title) {
        this.code = code;
        this.inventory = Bukkit.createInventory(this, 27, title);
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    static void open(Player player, LinkCode code, long minutes, DiscordLinkPlugin plugin) {
        LinkMenu menu = new LinkMenu(code, plugin.messages().get("gui-title"));
        ItemStack filler = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int slot = 0; slot < menu.inventory.getSize(); slot++) {
            menu.inventory.setItem(slot, filler);
        }
        menu.inventory.setItem(CODE_SLOT, item(Material.PAPER, "&e&l" + code.code(), List.of(
                "&7Your link code",
                "&7Expires in &f" + minutes + " &7minute(s)",
                "",
                "&aClick to copy it")));
        if (!plugin.settings().discord().inviteUrl().isEmpty()) {
            menu.inventory.setItem(INVITE_SLOT, item(Material.NETHER_STAR, "&9&lJoin our Discord", List.of(
                    "&7Click for an invite link in chat")));
        }
        menu.inventory.setItem(HELP_SLOT, item(Material.BOOK, "&b&lHow to link", List.of(
                "&71. Join our Discord server",
                "&72. Run &f/link " + code.code(),
                "&73. Done")));
        player.openInventory(menu.inventory);
    }

    private static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Messages.format(name).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(line -> Messages.format(line).decoration(TextDecoration.ITALIC, false)).toList());
        item.setItemMeta(meta);
        return item;
    }

    /** A clickable invite line in chat; nothing when no invite is configured. */
    static void sendInvite(Player player, String invite) {
        if (!invite.isEmpty()) {
            player.sendMessage(Component.text("[Click here to join our Discord]", NamedTextColor.BLUE, TextDecoration.UNDERLINED)
                    .clickEvent(ClickEvent.openUrl(invite)));
        }
    }

    private static Component copyable(String code) {
        return Component.text(code, NamedTextColor.GOLD, TextDecoration.BOLD)
                .clickEvent(ClickEvent.copyToClipboard(code))
                .hoverEvent(HoverEvent.showText(Component.text("Click to copy", NamedTextColor.GREEN)));
    }

    public static final class Listener implements org.bukkit.event.Listener {

        private final DiscordLinkPlugin plugin;

        public Listener(DiscordLinkPlugin plugin) {
            this.plugin = plugin;
        }

        @EventHandler(ignoreCancelled = true)
        public void onDrag(InventoryDragEvent event) {
            if (event.getInventory().getHolder() instanceof LinkMenu) {
                event.setCancelled(true);
            }
        }

        @EventHandler
        public void onClick(InventoryClickEvent event) {
            if (!(event.getInventory().getHolder() instanceof LinkMenu menu)) {
                return;
            }
            // also covers shift-clicks and number keys from the player's own inventory
            event.setCancelled(true);
            if (!(event.getWhoClicked() instanceof Player player)) {
                return;
            }
            if (event.getRawSlot() == CODE_SLOT) {
                showCode(player, menu.code.code());
            } else if (event.getRawSlot() == INVITE_SLOT) {
                player.closeInventory();
                sendInvite(player, plugin.settings().discord().inviteUrl());
            }
        }

        private void showCode(Player player, String code) {
            player.closeInventory();
            player.sendActionBar(Component.text("Click the code to copy it", NamedTextColor.GREEN));
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
            player.sendMessage(Component.text("Your link code: ", NamedTextColor.GRAY).append(copyable(code)));
            // opening the book in the same tick as the close can be lost on the client
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) {
                    player.openBook(book(code));
                }
            });
        }

        private static ItemStack book(String code) {
            ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
            BookMeta meta = (BookMeta) book.getItemMeta();
            meta.setTitle("Link code");
            meta.setAuthor("DiscordLink");
            meta.addPages(Component.text("Your link code:\n\n", NamedTextColor.DARK_GRAY)
                    .append(copyable(code))
                    .append(Component.text("\n\nClick the code to copy it, then run /link with it in Discord.",
                            NamedTextColor.GRAY)));
            book.setItemMeta(meta);
            return book;
        }
    }
}
