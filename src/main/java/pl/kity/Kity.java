package pl.kity;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class Kity extends JavaPlugin implements Listener {

    private static final class Kit {
        String nazwa;
        List<String> rangi = new ArrayList<>(); // "all" = każdy
        long coIle;                             // sekundy, 0 = bez limitu
        final ItemStack[] itemy = new ItemStack[54];

        int ile() { return (int) Arrays.stream(itemy).filter(Objects::nonNull).count(); }
    }

    private static final class Menu implements InventoryHolder {
        final Map<Integer, String> kity = new HashMap<>();
        Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    private static final class Edytor implements InventoryHolder {
        final String kit; Inventory inv;
        Edytor(String kit) { this.kit = kit; }
        @Override public Inventory getInventory() { return inv; }
    }

    // te same nazwy co w pluginie Rangi
    private static final List<String> RANGI = List.of("wlasciciel", "wspolwlasciciel", "glownyadmin", "admin",
            "mlodszyadmin", "technik", "mod", "mlodszymod", "czatmod", "pomocnik", "tworca", "mediaplus", "media",
            "lgvip", "vsvip", "kvip", "svip", "mvip", "vip", "ziom", "mikolaj", "gracz");
    private static final Map<String, String> SKROTY = Map.ofEntries(
            Map.entry("owner", "wlasciciel"), Map.entry("właściciel", "wlasciciel"),
            Map.entry("coowner", "wspolwlasciciel"), Map.entry("cowner", "wspolwlasciciel"),
            Map.entry("headadmin", "glownyadmin"), Map.entry("jradmin", "mlodszyadmin"),
            Map.entry("jrmod", "mlodszymod"), Map.entry("chatmod", "czatmod"),
            Map.entry("helper", "pomocnik"), Map.entry("tech", "technik"),
            Map.entry("twórca", "tworca"), Map.entry("mikołaj", "mikolaj"));

    private final Map<String, Kit> kity = new LinkedHashMap<>();
    private File plik;
    private YamlConfiguration dane;

    @Override
    public void onEnable() {
        plik = new File(getDataFolder(), "data.yml");
        dane = new YamlConfiguration();
        if (plik.exists()) {
            // uszkodzonego pliku nie nadpisujemy pustym
            try { dane.load(plik); }
            catch (Exception e) { throw new IllegalStateException("Nie można wczytać data.yml", e); }
        }
        wczytaj();
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof Edytor ed) zachowaj(ed);
            if (h instanceof Edytor || h instanceof Menu) p.closeInventory();
        }
    }

    // ---------- komendy ----------

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equals("zrob")) { zrob(s, a); return true; }
        if (!(s instanceof Player p)) { msg(s, "Tylko w grze.", NamedTextColor.RED); return true; }
        if (a.length == 0) { menu(p); return true; }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (!p.hasPermission("kity.admin") || a.length != 2 || (!sub.equals("itemy") && !sub.equals("usun"))) {
            msg(p, p.hasPermission("kity.admin") ? "Użycie: /kit, /kit itemy <nazwa>, /kit usun <nazwa>" : "Użycie: /kit",
                    NamedTextColor.RED);
            return true;
        }
        String id = a[1].toLowerCase(Locale.ROOT);
        Kit kit = kity.get(id);
        if (kit == null) { msg(p, "Nie ma takiego kitu. Stwórz go: /zrob kit " + a[1] + " all 24h", NamedTextColor.RED); return true; }
        boolean edytowany = Bukkit.getOnlinePlayers().stream().anyMatch(o ->
                o.getOpenInventory().getTopInventory().getHolder() instanceof Edytor ed && ed.kit.equals(id));
        if (edytowany) { msg(p, "Ktoś właśnie edytuje ten kit.", NamedTextColor.RED); return true; }
        if (sub.equals("usun")) {
            kity.remove(id);
            dane.set("kity." + id, null);
            dane.set("odebrane." + id, null);
            zapisz();
            msg(p, "Usunięto kit " + kit.nazwa, NamedTextColor.GREEN);
            return true;
        }
        Edytor ed = new Edytor(id);
        ed.inv = Bukkit.createInventory(ed, 54, ramka("Itemy: " + kit.nazwa));
        ed.inv.setContents(kit.itemy.clone());
        p.openInventory(ed.inv);
        return true;
    }

    private void zrob(CommandSender s, String[] a) {
        if (a.length < 3 || !a[0].equalsIgnoreCase("kit") || !a[1].matches("[\\p{L}\\p{N}_]{1,16}")) { pomoc(s); return; }
        // ostatni argument to czas (jeśli go podano), przed nim rangi
        int koniec = a.length;
        long coIle = -1;
        if (a.length > 3 && czas(a[a.length - 1]) >= 0) { coIle = czas(a[a.length - 1]); koniec--; }
        List<String> rangi = new ArrayList<>();
        for (String r : String.join(",", Arrays.copyOfRange(a, 2, koniec)).toLowerCase(Locale.ROOT).split(",")) {
            if (r.isBlank()) continue;
            String nazwa = SKROTY.getOrDefault(r, r);
            if (!nazwa.equals("all") && !RANGI.contains(nazwa)) {
                msg(s, "Nie ma rangi " + r + ". Rangi: all, " + String.join(", ", RANGI), NamedTextColor.RED);
                return;
            }
            rangi.add(nazwa);
        }
        if (rangi.isEmpty()) { pomoc(s); return; }
        String id = a[1].toLowerCase(Locale.ROOT);
        Kit stary = kity.get(id);
        Kit kit = stary == null ? new Kit() : stary;
        kit.nazwa = a[1];
        kit.rangi = rangi.contains("all") ? List.of("all") : rangi;
        kit.coIle = coIle >= 0 ? coIle : stary == null ? 86400 : kit.coIle;
        kity.put(id, kit);
        zapiszKit(id, kit);
        msg(s, "Kit " + kit.nazwa + " | rangi: " + String.join(", ", kit.rangi) + " | co " + opis(kit.coIle)
                + ". Itemy: /kit itemy " + kit.nazwa, NamedTextColor.GREEN);
    }

    private static void pomoc(CommandSender s) {
        msg(s, "Użycie: /zrob kit <nazwa> <rangi po przecinku lub all> [co ile]", NamedTextColor.RED);
        msg(s, "Np. /zrob kit vip vip,svip,mvip 12h   (czas: 30s, 10m, 12h, 7d, 0 = bez limitu)", NamedTextColor.GRAY);
    }

    /** Zwraca sekundy albo -1, gdy to nie jest czas. */
    private static long czas(String s) {
        String v = s.toLowerCase(Locale.ROOT);
        if (v.equals("0")) return 0;
        if (!v.matches("\\d{1,4}[smhd]")) return -1;
        long n = Long.parseLong(v.substring(0, v.length() - 1));
        return switch (v.charAt(v.length() - 1)) {
            case 's' -> n;
            case 'm' -> n * 60;
            case 'h' -> n * 3600;
            default -> n * 86400;
        };
    }

    private static String opis(long s) {
        if (s == 0) return "bez limitu";
        StringBuilder out = new StringBuilder();
        if (s >= 86400) out.append(s / 86400).append("d ");
        if (s % 86400 >= 3600) out.append(s % 86400 / 3600).append("h ");
        if (s % 3600 >= 60) out.append(s % 3600 / 60).append("min ");
        if (s % 60 > 0) out.append(s % 60).append("s");
        return out.toString().trim();
    }

    /** EssentialsX też ma /kit, więc kierujemy komendę do tego pluginu. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onKomenda(PlayerCommandPreprocessEvent e) {
        String m = e.getMessage();
        String pierwsze = m.split(" ", 2)[0];
        if (pierwsze.equalsIgnoreCase("/kit") || pierwsze.equalsIgnoreCase("/kits"))
            e.setMessage("/kity:kit" + m.substring(pierwsze.length()));
    }

    // ---------- GUI ----------

    /** Ranga z pluginu Rangi; bez niego każdy jest graczem. */
    private String ranga(Player p) {
        Plugin rangi = Bukkit.getPluginManager().getPlugin("Rangi");
        if (rangi == null) return "gracz";
        String r = YamlConfiguration.loadConfiguration(new File(rangi.getDataFolder(), "data.yml"))
                .getString(p.getUniqueId().toString(), "gracz");
        return SKROTY.getOrDefault(r, r);
    }

    private long zostalo(Player p, String id, Kit kit) {
        long ostatnio = dane.getLong("odebrane." + id + "." + p.getUniqueId());
        if (ostatnio == 0 || kit.coIle == 0) return 0;
        return Math.max(0, (ostatnio + kit.coIle * 1000 - System.currentTimeMillis() + 999) / 1000);
    }

    /** Ta sama kolorowa ramka co w skrzynkach (czcionka skrzynki:gui z paczki tekstur). */
    private static Component ramka(String tytul) {
        Key font = Key.key("skrzynki", "gui");
        int szerokosc = tytul.length() * 6;
        return Component.text()
                .append(Component.text(odstep(-8) + (char) 0xE004, NamedTextColor.WHITE).font(font)) // złota
                .append(Component.text(odstep(88 - szerokosc / 2 - 177)).font(font))
                .append(Component.text(tytul, NamedTextColor.WHITE))
                .build();
    }

    private static String odstep(int piksele) {
        StringBuilder out = new StringBuilder();
        int zostalo = -piksele;
        for (int bit = 7; bit >= 0; bit--)
            while (zostalo >= 1 << bit) { out.append((char) (0xF800 + bit)); zostalo -= 1 << bit; }
        return out.toString();
    }

    private static Component linia(String s, NamedTextColor kolor) {
        return Component.text(s, kolor).decoration(TextDecoration.ITALIC, false);
    }

    private void menu(Player p) {
        Menu menu = new Menu();
        menu.inv = Bukkit.createInventory(menu, 54, ramka("Kity"));
        String ranga = ranga(p);
        List<String> ids = new ArrayList<>(kity.keySet());
        int n = Math.min(ids.size(), 28); // 4 rzędy po 7
        int rzedy = (n + 6) / 7;
        for (int i = 0; i < n; i++) {
            Kit kit = kity.get(ids.get(i));
            int wRzedzie = Math.min(7, n - i / 7 * 7);
            int k = i % 7;
            // wyśrodkowanie: przy parzystej liczbie środkowa kolumna zostaje pusta
            int kolumna = wRzedzie % 2 == 1 ? (9 - wRzedzie) / 2 + k
                    : (k < wRzedzie / 2 ? 4 - wRzedzie / 2 + k : 5 + k - wRzedzie / 2);
            int slot = ((6 - rzedy) / 2 + i / 7) * 9 + kolumna;

            ItemStack ikona = Arrays.stream(kit.itemy).filter(Objects::nonNull).findFirst()
                    .map(x -> new ItemStack(x.getType())).orElse(new ItemStack(Material.CHEST));
            boolean moze = kit.rangi.contains("all") || kit.rangi.contains(ranga);
            long czekaj = zostalo(p, ids.get(i), kit);
            ItemMeta m = ikona.getItemMeta();
            m.displayName(Component.text("Kit " + kit.nazwa, NamedTextColor.GOLD, TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            List<Component> lore = new ArrayList<>();
            lore.add(linia("Dla: " + (kit.rangi.contains("all") ? "wszystkich" : String.join(", ", kit.rangi)), NamedTextColor.GRAY));
            lore.add(linia("Co: " + opis(kit.coIle), NamedTextColor.GRAY));
            lore.add(Component.empty());
            int pokazane = 0;
            for (ItemStack it : kit.itemy) {
                if (it == null) continue;
                if (++pokazane > 8) { lore.add(linia("... i " + (kit.ile() - 8) + " więcej", NamedTextColor.DARK_GRAY)); break; }
                lore.add(linia(it.getAmount() + "x ", NamedTextColor.DARK_GRAY)
                        .append(Component.translatable(it.getType().translationKey(), NamedTextColor.WHITE)));
            }
            lore.add(Component.empty());
            lore.add(!moze ? linia("✖ Nie dla Twojej rangi", NamedTextColor.RED)
                    : czekaj > 0 ? linia("⌛ Dostępny za " + opis(czekaj), NamedTextColor.YELLOW)
                    : linia("▶ Kliknij, aby odebrać", NamedTextColor.GREEN));
            m.lore(lore);
            m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
            ikona.setItemMeta(m);
            menu.inv.setItem(slot, ikona);
            menu.kity.put(slot, ids.get(i));
        }
        if (n == 0) {
            ItemStack brak = new ItemStack(Material.BARRIER);
            ItemMeta m = brak.getItemMeta();
            m.displayName(linia("Nie ma jeszcze żadnych kitów", NamedTextColor.RED));
            brak.setItemMeta(m);
            menu.inv.setItem(22, brak);
        }
        p.openInventory(menu.inv);
    }

    private void odbierz(Player p, String id) {
        Kit kit = kity.get(id);
        if (kit == null) return;
        if (!kit.rangi.contains("all") && !kit.rangi.contains(ranga(p))) { msg(p, "Ten kit nie jest dla Twojej rangi.", NamedTextColor.RED); return; }
        long czekaj = zostalo(p, id, kit);
        if (czekaj > 0) { msg(p, "Ten kit odbierzesz za " + opis(czekaj), NamedTextColor.YELLOW); return; }
        if (kit.ile() == 0) { msg(p, "Ten kit jest jeszcze pusty.", NamedTextColor.RED); return; }
        long wolne = Arrays.stream(p.getInventory().getStorageContents()).filter(x -> x == null || x.getType().isAir()).count();
        if (wolne < kit.ile()) { msg(p, "Zrób miejsce w ekwipunku: potrzeba " + kit.ile() + " wolnych slotów.", NamedTextColor.RED); return; }
        dane.set("odebrane." + id + "." + p.getUniqueId(), System.currentTimeMillis());
        zapisz();
        for (ItemStack it : kit.itemy)
            if (it != null) p.getInventory().addItem(it.clone()).values()
                    .forEach(reszta -> p.getWorld().dropItem(p.getLocation(), reszta));
        msg(p, "Odebrano kit " + kit.nazwa + "!", NamedTextColor.GREEN);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        String id = menu.kity.get(e.getRawSlot());
        if (id != null && e.getWhoClicked() instanceof Player p && (e.isLeftClick() || e.isRightClick()))
            Bukkit.getScheduler().runTask(this, () -> { p.closeInventory(); odbierz(p, id); });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Edytor ed) {
            zachowaj(ed);
            msg(e.getPlayer(), "Zapisano itemy kitu.", NamedTextColor.GREEN);
        }
    }

    // ---------- dane ----------

    private void zachowaj(Edytor ed) {
        Kit kit = kity.get(ed.kit);
        if (kit == null) return;
        for (int i = 0; i < 54; i++) {
            ItemStack it = ed.inv.getItem(i);
            kit.itemy[i] = it == null || it.getType().isAir() ? null : it.clone();
        }
        zapiszKit(ed.kit, kit);
    }

    private void zapiszKit(String id, Kit kit) {
        String b = "kity." + id;
        dane.set(b, null);
        dane.set(b + ".nazwa", kit.nazwa);
        dane.set(b + ".rangi", kit.rangi);
        dane.set(b + ".coIle", kit.coIle);
        for (int i = 0; i < 54; i++) if (kit.itemy[i] != null) dane.set(b + ".itemy." + i, kit.itemy[i]);
        zapisz();
    }

    private void zapisz() {
        try { dane.save(plik); }
        catch (IOException e) { getLogger().severe("Nie można zapisać data.yml: " + e.getMessage()); }
    }

    private void wczytaj() {
        ConfigurationSection sekcja = dane.getConfigurationSection("kity");
        if (sekcja == null) return;
        for (String id : sekcja.getKeys(false)) {
            Kit kit = new Kit();
            kit.nazwa = sekcja.getString(id + ".nazwa", id);
            kit.rangi = sekcja.getStringList(id + ".rangi");
            kit.coIle = sekcja.getLong(id + ".coIle");
            for (int i = 0; i < 54; i++) kit.itemy[i] = sekcja.getItemStack(id + ".itemy." + i);
            kity.put(id, kit);
        }
    }

    private static void msg(CommandSender s, String tekst, NamedTextColor kolor) { s.sendMessage(Component.text(tekst, kolor)); }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        if (!s.hasPermission("kity.admin")) return List.of();
        List<String> out = new ArrayList<>();
        if (cmd.getName().equals("zrob")) {
            if (a.length == 1) out.add("kit");
            else if (a.length == 3) { out.add("all"); out.addAll(RANGI); }
            else if (a.length == 4) out.addAll(List.of("1h", "12h", "24h", "7d", "0"));
        } else if (a.length == 1) out.addAll(List.of("itemy", "usun"));
        else if (a.length == 2) kity.values().forEach(k -> out.add(k.nazwa));
        String ost = a[a.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(ost));
        return out;
    }
}
