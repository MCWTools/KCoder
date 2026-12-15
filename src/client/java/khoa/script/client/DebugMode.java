package khoa.script.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import khoa.script.KhoaScript;
import khoa.script.lang.KcdError;
import khoa.script.lang.LogConsole;
import khoa.script.lang.Registry;

/**
 * Developer mode, OFF by default and only switched on by the player with {@code /kcoder debug true}. While it is off nothing is recorded and
 * crash() / kick() refuse to run. While it is on, two further opt-in switches (both off by default) exist:
 * <ul>
 * <li>{@code log}: every line of the KCoder log (prints, info, warnings, errors) is appended to kcoder/Kcoder.log;</li>
 * <li>{@code chatlog}: every chat message and command the player sends is appended to the same file.</li>
 * </ul>
 */
public final class DebugMode {
	public static final String DEBUG = "debug";
	public static final String LOG = "debug_log";
	public static final String CHAT_LOG = "debug_chat_log";

	private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("kcoder").resolve("Kcoder.log");
	private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
	private static boolean sessionMarked;
	private static volatile String pendingCrash;

	private DebugMode() {
	}

	public static Path file() {
		return FILE;
	}

	public static boolean enabled() {
		return Kcd.getBool(DEBUG, false);
	}

	public static boolean logEnabled() {
		return enabled() && Kcd.getBool(LOG, false);
	}

	public static boolean chatLogEnabled() {
		return enabled() && Kcd.getBool(CHAT_LOG, false);
	}

	public static void init() {
		Kcd.ENGINE.console.listen(line -> {
			if (logEnabled()) {
				String where = line.file() == null ? "" : " (" + line.file() + ":" + line.line() + ")";
				String src = line.source().isEmpty() ? "" : " [" + line.source() + "]";
				write(line.level().name(), src.trim() + where + " " + line.message());
			}
		});
		ClientSendMessageEvents.CHAT.register(message -> {
			if (chatLogEnabled()) {
				write("CHAT", message);
			}
		});
		ClientSendMessageEvents.COMMAND.register(command -> {
			if (chatLogEnabled()) {
				write("COMMAND", "/" + command);
			}
		});
	}

	/** One line per call, flushed to disk at once so the file is complete even if the game crashes right after. */
	private static synchronized void write(String kind, String text) {
		try {
			Files.createDirectories(FILE.getParent());
			StringBuilder sb = new StringBuilder();
			if (!sessionMarked) {
				sessionMarked = true;
				sb.append("==== KCoder log session ").append(LocalDateTime.now().format(TIME)).append(" ====\n");
			}
			sb.append(LocalDateTime.now().format(TIME)).append(" [").append(kind).append("] ").append(text.replace("\r", "").replace("\n", "\n    ")).append('\n');
			Files.writeString(FILE, sb.toString(), StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			KhoaScript.LOGGER.warn("Cannot write {}", FILE, e);
		}
	}

	public static void requireEnabled(String function) {
		if (!enabled()) {
			throw new KcdError(function + "() is disabled", 0).withHint("the player has to run /kcoder debug true first");
		}
	}

	/** crash(): the actual throw happens at the end of a client tick, outside the interpreter, so nothing can catch it. */
	public static void requestCrash(String message) {
		requireEnabled("crash");
		pendingCrash = message == null || message.isBlank() ? "KCoder triggered crash()" : "KCoder triggered crash(): " + message;
	}

	public static void tick(Minecraft mc) {
		String m = pendingCrash;
		if (m != null) {
			pendingCrash = null;
			throw new ReportedException(CrashReport.forThrowable(new IllegalStateException(m), m));
		}
	}

	public static void kick(String message) {
		requireEnabled("kick");
		Minecraft mc = Minecraft.getInstance();
		if (mc.getConnection() == null) {
			throw new KcdError("kick(): you are not connected", 0);
		}
		String text = message == null || message.isEmpty() ? "Kicked by KCoder kick()" : message.replaceAll("&(?=[0-9a-fk-orA-FK-OR])", "§");
		mc.getConnection().getConnection().disconnect(Component.literal(text));
	}

	public static void register() {
		Registry r = Registry.get();
		r.def("debug", "crash(message?:string)", "Crashes the game on purpose with the error \"KCoder triggered crash()\" (plus your message). For testing code, not for harm. Only works after the player ran /kcoder debug true.", a -> {
			requestCrash(a.has(0) ? a.str(0) : null);
			return null;
		}).client();
		r.def("debug", "kick(message?:string)", "Disconnects yourself from the server / world and shows the message on the disconnect screen (& colour codes work). Only works after the player ran /kcoder debug true.", a -> {
			kick(a.has(0) ? a.str(0) : null);
			return null;
		}).client();
	}

	static Class<?> keep() {
		return LogConsole.class;
	}
}
