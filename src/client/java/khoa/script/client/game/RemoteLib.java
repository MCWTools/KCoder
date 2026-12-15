package khoa.script.client.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import khoa.script.KhoaScript;
import khoa.script.client.ScriptRuntime;
import khoa.script.lang.KcdError;
import khoa.script.lang.Registry;

/**
 * Local trigger between game windows on the same computer: local_call(id, msg?) in one window runs on_remote_call() in every other window.
 * Every window listens on the first free loopback port of PORT_FIRST..PORT_LAST (127.0.0.1 only, never reachable from the network);
 * local_call connects to all the other ports of that range. One line per call: kind+id, tab, msg (backslash escaped).
 */
public final class RemoteLib {
	private static final Registry R = Registry.get();
	private static final int PORT_FIRST = 47800;
	private static final int PORT_LAST = 47819;
	private static final int MAX_LINE = 16_384;
	private static volatile int ownPort = -1;
	private static volatile ServerSocket server;

	private RemoteLib() {
	}

	public static void register() {
		R.def("client", "local_call(id:any, msg?:string=\"\") -> number",
			"Sends a call to every OTHER game window running on this computer (another Minecraft instance); there on_remote_call() runs with call.id and call.msg. Returns how many windows received it. Only 127.0.0.1 is used, so it never leaves your PC.",
			a -> {
				Object id = a.obj(0);
				if (!(id instanceof Number) && !(id instanceof String)) {
					throw new KcdError("local_call needs a number or a text as id", 0);
				}
				return (double) send(id, a.str(1, ""));
			}).client().example("local_call(10000)");
		startListener();
	}

	private static String escape(String s) {
		return s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
	}

	private static String unescape(String s) {
		StringBuilder b = new StringBuilder(s.length());
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c == '\\' && i + 1 < s.length()) {
				char n = s.charAt(++i);
				b.append(n == 'n' ? '\n' : n == 'r' ? '\r' : n == 't' ? '\t' : n);
			} else {
				b.append(c);
			}
		}
		return b.toString();
	}

	private static int send(Object id, String msg) {
		String idText = id instanceof Number n ? "n" + (n.doubleValue() == Math.rint(n.doubleValue()) && Math.abs(n.doubleValue()) < 1e15 ? Long.toString(n.longValue()) : Double.toString(n.doubleValue())) : "s" + id;
		byte[] line = (escape(idText) + "\t" + escape(msg) + "\n").getBytes(StandardCharsets.UTF_8);
		int delivered = 0;
		for (int port = PORT_FIRST; port <= PORT_LAST; port++) {
			if (port == ownPort) {
				continue;
			}
			try (Socket s = new Socket()) {
				s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 150);
				s.setTcpNoDelay(true);
				OutputStream out = s.getOutputStream();
				out.write(line);
				out.flush();
				delivered++;
			} catch (IOException ignored) {
				// nothing listens on this port
			}
		}
		return delivered;
	}

	private static void startListener() {
		for (int port = PORT_FIRST; port <= PORT_LAST; port++) {
			try {
				ServerSocket ss = new ServerSocket(port, 16, InetAddress.getLoopbackAddress());
				server = ss;
				ownPort = port;
				Thread t = new Thread(() -> acceptLoop(ss), "KCoder-local-call");
				t.setDaemon(true);
				t.start();
				KhoaScript.LOGGER.info("KCoder local call listening on 127.0.0.1:{}", port);
				return;
			} catch (IOException busy) {
				// next port
			}
		}
		KhoaScript.LOGGER.warn("KCoder local call: no free port in {}-{}, on_remote_call is off in this window", PORT_FIRST, PORT_LAST);
	}

	private static void acceptLoop(ServerSocket ss) {
		while (!ss.isClosed()) {
			try {
				Socket s = ss.accept();
				Thread t = new Thread(() -> handle(s), "KCoder-local-call-client");
				t.setDaemon(true);
				t.start();
			} catch (IOException e) {
				return;
			}
		}
	}

	private static void handle(Socket s) {
		try (s; BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))) {
			s.setSoTimeout(2000);
			String line = in.readLine();
			if (line == null || line.length() > MAX_LINE) {
				return;
			}
			int tab = line.indexOf('\t');
			if (tab < 1) {
				return;
			}
			String idText = unescape(line.substring(0, tab));
			String msg = unescape(line.substring(tab + 1));
			Object id;
			if (idText.startsWith("n")) {
				try {
					id = Double.parseDouble(idText.substring(1));
				} catch (NumberFormatException e) {
					return;
				}
			} else {
				id = idText.substring(1);
			}
			Object callId = id;
			G.mc().execute(() -> {
				Map<Object, Object> call = new LinkedHashMap<>();
				call.put("id", callId);
				call.put("msg", msg);
				ScriptRuntime.onRemoteCall(callId, msg, call);
			});
		} catch (IOException ignored) {
			// broken connection: drop it
		}
	}
}
