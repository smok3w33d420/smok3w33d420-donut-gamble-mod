package smok3.donuttracker;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Smok3 Donut Tracker - made by smok3.
 *
 * Client-side helper: it only records numbers YOU type in and does the math.
 * It does not click, buy, sell, bet or send anything to the server for you.
 */
public class SmokTracker implements ClientModInitializer {
    public static final String MOD_ID = "smok3_donut_tracker";
    private static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("smok3-donut-tracker.json");
    private static final String HEADER = "\u00a76[Donut Tracker] \u00a77made by smok3";

    /** Saved data. */
    static class Data {
        Map<String, List<Double>> prices = new TreeMap<>();
        double won = 0;
        double lost = 0;
        int wins = 0;
        int losses = 0;
        // gamble tracker (you are the house)
        List<Bet> gamble = new ArrayList<>();
        int nextId = 1;
        double mult = 2;
        double houseIn = 0;
        double houseOut = 0;
        boolean auto = true;     // auto-log "<name> paid you $X" as a pending bet
        boolean payFull = false; // /pay amount as shorthand like 200m (set true for full digits)
    }

    static class Bet {
        int id;
        String player;
        double amount;
        double mult;
        String status;
    }

    private static Data data = new Data();
    private static final Pattern PAID = Pattern.compile("(?i)(\\w{3,16}) paid you \\$?([\\d.,]+\\s?[kmbt]?)");

    @Override
    public void onInitializeClient() {
        load();
        LOG.info("Smok3 Donut Tracker loaded - made by smok3");
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !data.auto) return;
            Matcher m = PAID.matcher(message.getString());
            if (m.find()) onPaid(m.group(1), m.group(2));
        });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommands.literal("smok")
                .executes(c -> help(c.getSource()))
                .then(ClientCommands.literal("help").executes(c -> help(c.getSource())))
                .then(ClientCommands.literal("about").executes(c -> {
                    send(c.getSource(), HEADER);
                    send(c.getSource(), "\u00a77Auction price tracker, bet/gamble history and profit calculator.");
                    return 1;
                }))
                .then(ClientCommands.literal("ah")
                    .then(ClientCommands.literal("log")
                        .then(ClientCommands.argument("item", StringArgumentType.word())
                            .then(ClientCommands.argument("price", StringArgumentType.word())
                                .executes(c -> ahLog(c.getSource(),
                                    StringArgumentType.getString(c, "item"),
                                    StringArgumentType.getString(c, "price"))))))
                    .then(ClientCommands.literal("avg")
                        .then(ClientCommands.argument("item", StringArgumentType.word())
                            .executes(c -> ahAvg(c.getSource(), StringArgumentType.getString(c, "item")))))
                    .then(ClientCommands.literal("list").executes(c -> ahList(c.getSource())))
                    .then(ClientCommands.literal("clear")
                        .then(ClientCommands.argument("item", StringArgumentType.word())
                            .executes(c -> ahClear(c.getSource(), StringArgumentType.getString(c, "item")))))
                    .then(ClientCommands.literal("flip")
                        .then(ClientCommands.argument("buy", StringArgumentType.word())
                            .then(ClientCommands.argument("sell", StringArgumentType.word())
                                .executes(c -> flip(c.getSource(),
                                    StringArgumentType.getString(c, "buy"),
                                    StringArgumentType.getString(c, "sell"), "0"))
                                .then(ClientCommands.argument("fee", StringArgumentType.word())
                                    .executes(c -> flip(c.getSource(),
                                        StringArgumentType.getString(c, "buy"),
                                        StringArgumentType.getString(c, "sell"),
                                        StringArgumentType.getString(c, "fee"))))))))
                .then(ClientCommands.literal("bet")
                    .then(ClientCommands.literal("win")
                        .then(ClientCommands.argument("amount", StringArgumentType.word())
                            .executes(c -> bet(c.getSource(), true, StringArgumentType.getString(c, "amount")))))
                    .then(ClientCommands.literal("lose")
                        .then(ClientCommands.argument("amount", StringArgumentType.word())
                            .executes(c -> bet(c.getSource(), false, StringArgumentType.getString(c, "amount")))))
                    .then(ClientCommands.literal("stats").executes(c -> betStats(c.getSource())))
                    .then(ClientCommands.literal("reset").executes(c -> {
                        data.won = 0; data.lost = 0; data.wins = 0; data.losses = 0;
                        save();
                        send(c.getSource(), "\u00a7aBet history reset.");
                        return 1;
                    })));
            dispatcher.register(root);
            dispatcher.register(ClientCommands.literal("smok").then(gambleTree()));
        });
    }

    // ---------- commands ----------

    private static int help(FabricClientCommandSource s) {
        send(s, HEADER);
        send(s, "\u00a7e/smok ah log <item> <price> \u00a77- save an auction price you saw");
        send(s, "\u00a7e/smok ah avg <item> \u00a77- avg / min / max / last for an item");
        send(s, "\u00a7e/smok ah list \u00a77- all tracked items");
        send(s, "\u00a7e/smok ah clear <item> \u00a77- forget an item's prices");
        send(s, "\u00a7e/smok ah flip <buy> <sell> [fee%] \u00a77- profit calculator");
        send(s, "\u00a7e/smok bet win|lose <amount> \u00a77- log a bet result");
        send(s, "\u00a7e/smok bet stats \u00a77- net profit and win rate");
        send(s, "\u00a7e/smok bet reset \u00a77- wipe bet history");
        send(s, "\u00a7e/smok gamble bet <player> <amount> [mult] \u00a77- log a bet someone sent you");
        send(s, "\u00a7e/smok gamble win|loss <id> \u00a77- resolve it (win gives a /pay button, x2 by default)");
        send(s, "\u00a7e/smok gamble list|stats|mult <n>|auto on|off|payfmt full|short|reset");
        send(s, "\u00a77Amounts accept k / m / b, e.g. 1.5m, 250k, 2b.");
        return 1;
    }

    private static int ahLog(FabricClientCommandSource s, String item, String priceStr) {
        double p = parse(priceStr);
        if (Double.isNaN(p) || p < 0) return bad(s, priceStr);
        data.prices.computeIfAbsent(item.toLowerCase(), k -> new ArrayList<>()).add(p);
        save();
        send(s, "\u00a7aLogged \u00a7f" + item + " \u00a7aat \u00a76$" + fmt(p));
        return 1;
    }

    private static int ahAvg(FabricClientCommandSource s, String item) {
        List<Double> list = data.prices.get(item.toLowerCase());
        if (list == null || list.isEmpty()) {
            send(s, "\u00a7cNo prices logged for " + item + ".");
            return 0;
        }
        double sum = 0, min = Double.MAX_VALUE, max = 0;
        for (double d : list) { sum += d; min = Math.min(min, d); max = Math.max(max, d); }
        List<Double> sorted = new ArrayList<>(list);
        Collections.sort(sorted);
        double median = sorted.size() % 2 == 1
            ? sorted.get(sorted.size() / 2)
            : (sorted.get(sorted.size() / 2 - 1) + sorted.get(sorted.size() / 2)) / 2.0;
        send(s, HEADER);
        send(s, "\u00a7f" + item + " \u00a77(" + list.size() + " logs)");
        send(s, "\u00a77Avg: \u00a76$" + fmt(sum / list.size()) + " \u00a77Median: \u00a76$" + fmt(median));
        send(s, "\u00a77Min: \u00a7a$" + fmt(min) + " \u00a77Max: \u00a7c$" + fmt(max)
            + " \u00a77Last: \u00a7f$" + fmt(list.get(list.size() - 1)));
        return 1;
    }

    private static int ahList(FabricClientCommandSource s) {
        if (data.prices.isEmpty()) {
            send(s, "\u00a77Nothing tracked yet. Use /smok ah log <item> <price>.");
            return 0;
        }
        send(s, HEADER);
        for (Map.Entry<String, List<Double>> e : data.prices.entrySet()) {
            List<Double> l = e.getValue();
            double sum = 0;
            for (double d : l) sum += d;
            send(s, "\u00a7f" + e.getKey() + " \u00a77- " + l.size() + " logs, avg \u00a76$" + fmt(sum / l.size()));
        }
        return 1;
    }

    private static int ahClear(FabricClientCommandSource s, String item) {
        if (data.prices.remove(item.toLowerCase()) != null) {
            save();
            send(s, "\u00a7aCleared " + item + ".");
            return 1;
        }
        send(s, "\u00a7cNothing logged for " + item + ".");
        return 0;
    }

    private static int flip(FabricClientCommandSource s, String buyStr, String sellStr, String feeStr) {
        double buy = parse(buyStr), sell = parse(sellStr);
        double fee = feeStr.endsWith("%") ? parse(feeStr.substring(0, feeStr.length() - 1)) : parse(feeStr);
        if (Double.isNaN(buy) || Double.isNaN(sell)) return bad(s, buyStr + " / " + sellStr);
        if (Double.isNaN(fee)) return bad(s, feeStr);
        double net = sell * (1 - fee / 100.0);
        double profit = net - buy;
        double roi = buy == 0 ? 0 : profit / buy * 100.0;
        String color = profit >= 0 ? "\u00a7a" : "\u00a7c";
        send(s, HEADER);
        send(s, "\u00a77Buy \u00a7f$" + fmt(buy) + " \u00a77Sell \u00a7f$" + fmt(sell) + " \u00a77Fee \u00a7f" + trim(fee) + "%");
        send(s, "\u00a77Profit: " + color + "$" + fmt(profit) + " \u00a77(" + color + trim(roi) + "%\u00a77)");
        return 1;
    }

    private static int bet(FabricClientCommandSource s, boolean win, String amountStr) {
        double a = parse(amountStr);
        if (Double.isNaN(a) || a < 0) return bad(s, amountStr);
        if (win) { data.won += a; data.wins++; } else { data.lost += a; data.losses++; }
        save();
        send(s, (win ? "\u00a7aWin logged: +$" : "\u00a7cLoss logged: -$") + fmt(a));
        return 1;
    }

    private static int betStats(FabricClientCommandSource s) {
        int total = data.wins + data.losses;
        double net = data.won - data.lost;
        double rate = total == 0 ? 0 : (double) data.wins / total * 100.0;
        String color = net >= 0 ? "\u00a7a" : "\u00a7c";
        send(s, HEADER);
        send(s, "\u00a77Bets: \u00a7f" + total + " \u00a77(W " + data.wins + " / L " + data.losses + ")  Win rate: \u00a7f" + trim(rate) + "%");
        send(s, "\u00a77Won: \u00a7a$" + fmt(data.won) + " \u00a77Lost: \u00a7c$" + fmt(data.lost));
        send(s, "\u00a77Net: " + color + "$" + fmt(net));
        return 1;
    }

    // ---------- gamble tracker (x2 payout helper) ----------

    private static LiteralArgumentBuilder<FabricClientCommandSource> gambleTree() {
        return ClientCommands.literal("gamble")
            .then(ClientCommands.literal("bet")
                .then(ClientCommands.argument("player", StringArgumentType.word())
                    .then(ClientCommands.argument("amount", StringArgumentType.word())
                        .executes(c -> gBet(c.getSource(),
                            StringArgumentType.getString(c, "player"),
                            StringArgumentType.getString(c, "amount"), null))
                        .then(ClientCommands.argument("mult", StringArgumentType.word())
                            .executes(c -> gBet(c.getSource(),
                                StringArgumentType.getString(c, "player"),
                                StringArgumentType.getString(c, "amount"),
                                StringArgumentType.getString(c, "mult")))))))
            .then(ClientCommands.literal("win")
                .then(ClientCommands.argument("id", IntegerArgumentType.integer(1))
                    .executes(c -> gResolve(c.getSource(), IntegerArgumentType.getInteger(c, "id"), true))))
            .then(ClientCommands.literal("loss")
                .then(ClientCommands.argument("id", IntegerArgumentType.integer(1))
                    .executes(c -> gResolve(c.getSource(), IntegerArgumentType.getInteger(c, "id"), false))))
            .then(ClientCommands.literal("list").executes(c -> gList(c.getSource())))
            .then(ClientCommands.literal("stats").executes(c -> gStats(c.getSource())))
            .then(ClientCommands.literal("mult")
                .then(ClientCommands.argument("value", StringArgumentType.word())
                    .executes(c -> {
                        double m = parse(StringArgumentType.getString(c, "value"));
                        if (Double.isNaN(m) || m <= 0) return bad(c.getSource(), StringArgumentType.getString(c, "value"));
                        data.mult = m;
                        save();
                        send(c.getSource(), "\u00a7aDefault payout multiplier is now x" + trim(m));
                        return 1;
                    })))
            .then(ClientCommands.literal("auto")
                .then(ClientCommands.literal("on").executes(c -> {
                    data.auto = true; save();
                    send(c.getSource(), "\u00a7aAuto-logging incoming payments is ON.");
                    return 1;
                }))
                .then(ClientCommands.literal("off").executes(c -> {
                    data.auto = false; save();
                    send(c.getSource(), "\u00a7cAuto-logging incoming payments is OFF.");
                    return 1;
                })))
            .then(ClientCommands.literal("payfmt")
                .then(ClientCommands.literal("full").executes(c -> {
                    data.payFull = true; save();
                    send(c.getSource(), "\u00a7a/pay will use full digits, e.g. /pay Steve 200000000");
                    return 1;
                }))
                .then(ClientCommands.literal("short").executes(c -> {
                    data.payFull = false; save();
                    send(c.getSource(), "\u00a7a/pay will use shorthand, e.g. /pay Steve 200m");
                    return 1;
                })))
            .then(ClientCommands.literal("reset").executes(c -> {
                data.gamble = new ArrayList<>();
                data.nextId = 1; data.houseIn = 0; data.houseOut = 0;
                save();
                send(c.getSource(), "\u00a7aGamble tracker reset.");
                return 1;
            }));
    }

    private static int gBet(FabricClientCommandSource s, String player, String amountStr, String multStr) {
        double a = parse(amountStr);
        double m = multStr == null ? data.mult : parse(multStr);
        if (Double.isNaN(a) || a <= 0) return bad(s, amountStr);
        if (Double.isNaN(m) || m <= 0) return bad(s, String.valueOf(multStr));
        Bet b = addBet(player, a, m);
        send(s, "\u00a7eBet #" + b.id + ": \u00a7f" + player + " \u00a77bet \u00a76$" + fmt(a) + " \u00a77(x" + trim(m) + ")");
        s.sendFeedback(betButtons(b));
        return 1;
    }

    private static Bet addBet(String player, double a, double m) {
        Bet b = new Bet();
        b.id = data.nextId++;
        b.player = player;
        b.amount = a;
        b.mult = m;
        b.status = "pending";
        data.gamble.add(b);
        save();
        return b;
    }

    /** Called when chat says "<name> paid you $X". Only reads chat; never sends anything. */
    private static void onPaid(String player, String amountStr) {
        double a = parse(amountStr.replace(" ", ""));
        if (Double.isNaN(a) || a <= 0) return;
        Bet b = addBet(player, a, data.mult);
        var me = Minecraft.getInstance().player;
        if (me == null) return;
        me.sendSystemMessage(Component.literal("\u00a7e[Auto] Bet #" + b.id + ": \u00a7f" + player + " \u00a77paid you \u00a76$" + fmt(a) + " \u00a77(x" + trim(b.mult) + ")"));
        me.sendSystemMessage(betButtons(b));
    }

    private static int gResolve(FabricClientCommandSource s, int id, boolean win) {
        Bet b = findBet(id);
        if (b == null) {
            send(s, "\u00a7cNo bet with id " + id + ". Use /smok gamble list.");
            return 0;
        }
        if (b.status.equals("pending")) {
            b.status = win ? "win" : "loss";
            data.houseIn += b.amount;
            if (win) data.houseOut += b.amount * b.mult;
            save();
        } else if (!b.status.equals(win ? "win" : "loss")) {
            send(s, "\u00a7cBet #" + id + " was already marked " + b.status + ".");
            return 0;
        }
        if (win) {
            double payout = b.amount * b.mult;
            String amt = payFmt(payout);
            send(s, "\u00a7aBet #" + id + " WIN \u00a77- " + b.player + " gets \u00a76$" + fmt(payout));
            s.sendFeedback(button("[PAY $" + fmt(payout) + " to " + b.player + "]", false, "/pay " + b.player + " " + amt,
                0xFFAA00, "Puts the pay command in your chat box. Press Enter to send it."));
        } else {
            send(s, "\u00a7cBet #" + id + " LOSS \u00a77- you keep \u00a76$" + fmt(b.amount) + " \u00a77from " + b.player);
        }
        return 1;
    }

    private static int gList(FabricClientCommandSource s) {
        send(s, HEADER);
        int n = 0;
        for (Bet b : data.gamble) {
            if (!b.status.equals("pending")) continue;
            n++;
            send(s, "\u00a7eBet #" + b.id + ": \u00a7f" + b.player + " \u00a77bet \u00a76$" + fmt(b.amount) + " \u00a77(x" + trim(b.mult) + ")");
            s.sendFeedback(betButtons(b));
        }
        if (n == 0) send(s, "\u00a77No pending bets. Use /smok gamble bet <player> <amount>.");
        return 1;
    }

    private static int gStats(FabricClientCommandSource s) {
        int w = 0, l = 0, p = 0;
        for (Bet b : data.gamble) {
            if (b.status.equals("win")) w++; else if (b.status.equals("loss")) l++; else p++;
        }
        double net = data.houseIn - data.houseOut;
        String color = net >= 0 ? "\u00a7a" : "\u00a7c";
        send(s, HEADER);
        send(s, "\u00a77Player wins: \u00a7f" + w + " \u00a77Player losses: \u00a7f" + l + " \u00a77Pending: \u00a7f" + p);
        send(s, "\u00a77Received: \u00a7a$" + fmt(data.houseIn) + " \u00a77Paid out: \u00a7c$" + fmt(data.houseOut));
        send(s, "\u00a77Your net: " + color + "$" + fmt(net) + " \u00a77(default x" + trim(data.mult) + ")");
        return 1;
    }

    private static Bet findBet(int id) {
        for (Bet b : data.gamble) if (b.id == id) return b;
        return null;
    }

    private static Component betButtons(Bet b) {
        return Component.empty()
            .append(button("[WIN x" + trim(b.mult) + "]", true, "smok gamble win " + b.id, 0x55FF55,
                "Mark as a player win and get the pay button"))
            .append(Component.literal("  "))
            .append(button("[LOSS]", true, "smok gamble loss " + b.id, 0xFF5555,
                "Mark as a player loss"));
    }

    /** run=true runs a client command when clicked; run=false only fills your chat box. */
    private static Component button(String label, boolean run, String command, int color, String hover) {
        return Component.literal(label).withStyle(st -> st
            .withColor(color)
            .withClickEvent(run ? new ClickEvent.RunCommand(command) : new ClickEvent.SuggestCommand(command))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    /** Exact amount for /pay: uses k/m/b only when it is exact, otherwise plain digits. */
    static String payFmt(double v) {
        long n = Math.round(v);
        if (data.payFull) return Long.toString(n);
        double[] units = {1e9, 1e6, 1e3};
        String[] sfx = {"b", "m", "k"};
        for (int i = 0; i < units.length; i++) {
            if (n >= units[i]) {
                double q = n / units[i];
                if (Math.abs(q * 1000 - Math.rint(q * 1000)) < 1e-6) {
                    String t = String.format(java.util.Locale.ROOT, "%.3f", q).replaceAll("0+$", "").replaceAll("\\.$", "");
                    return t + sfx[i];
                }
            }
        }
        return Long.toString(n);
    }

    // ---------- helpers ----------

    private static int bad(FabricClientCommandSource s, String what) {
        send(s, "\u00a7cCouldn't read \"" + what + "\". Use numbers like 5000, 250k, 1.5m, 2b.");
        return 0;
    }

    private static void send(FabricClientCommandSource s, String msg) {
        s.sendFeedback(Component.literal(msg));
    }

    /** Parses 1500, 1.5k, 2m, 3b. Returns NaN on failure. */
    static double parse(String in) {
        try {
            String t = in.trim().toLowerCase().replace(",", "").replace("$", "");
            double mult = 1;
            if (t.endsWith("k")) { mult = 1e3; t = t.substring(0, t.length() - 1); }
            else if (t.endsWith("m")) { mult = 1e6; t = t.substring(0, t.length() - 1); }
            else if (t.endsWith("b")) { mult = 1e9; t = t.substring(0, t.length() - 1); }
            else if (t.endsWith("t")) { mult = 1e12; t = t.substring(0, t.length() - 1); }
            return Double.parseDouble(t) * mult;
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    static String fmt(double v) {
        double abs = Math.abs(v);
        if (abs >= 1e9) return trim(v / 1e9) + "b";
        if (abs >= 1e6) return trim(v / 1e6) + "m";
        if (abs >= 1e3) return trim(v / 1e3) + "k";
        return trim(v);
    }

    static String trim(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.2f", v);
        if (s.contains(".")) s = s.replaceAll("0+$", "").replaceAll("\\.$", "");
        return s;
    }

    private static void load() {
        try {
            if (Files.exists(FILE)) {
                Data d = GSON.fromJson(Files.readString(FILE), Data.class);
                if (d != null) {
                    if (d.prices == null) d.prices = new TreeMap<>();
                    data = d;
                }
            }
        } catch (Exception e) {
            LOG.warn("Could not load tracker data", e);
        }
    }

    private static void save() {
        try {
            Files.writeString(FILE, GSON.toJson(data));
        } catch (IOException e) {
            LOG.warn("Could not save tracker data", e);
        }
    }
}
