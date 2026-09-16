package com.smartphonestore.remoteaccess;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.qrcode.QRCodeWriter;
import com.smartphonestore.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class RemoteAccessService {
    private static final Pattern BACKEND_STATE = Pattern.compile("\\\"BackendState\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");
    private static final Pattern SELF_DNS = Pattern.compile("\\\"Self\\\"\\s*:\\s*\\{.*?\\\"DNSName\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"", Pattern.DOTALL);
    private static final Pattern LOGIN_URL = Pattern.compile("https://login\\.tailscale\\.com/[^\\s]+", Pattern.CASE_INSENSITIVE);
    private final String configuredTargetUrl;

    public RemoteAccessService(@Value("${app.remote-access.target-url:http://127.0.0.1:8080}") String targetUrl) {
        this.configuredTargetUrl = targetUrl;
    }

    public RemoteAccessStatus status() {
        String targetUrl = effectiveTargetUrl();
        CommandResult status = runTailscale("status", "--json");
        if (!status.started()) {
            return new RemoteAccessStatus(false, false, false, null, null, null, null, null,
                    "Tailscale غير مثبت على هذا الجهاز.");
        }
        if (status.exitCode() != 0) {
            return new RemoteAccessStatus(true, false, false, null, null, null, null, null,
                    "تعذر قراءة حالة Tailscale. افتح Tailscale وسجل الدخول أولاً.");
        }
        try {
            String backendState = match(BACKEND_STATE, status.output());
            boolean connected = "Running".equalsIgnoreCase(backendState);
            String dns = match(SELF_DNS, status.output());
            if (dns != null) dns = dns.replaceAll("\\.$", "");
            if (!connected || dns == null || dns.isBlank()) {
                String message = connected
                        ? "الاتصال يعمل لكن اسم MagicDNS غير متوفر بعد. أعد الفحص بعد لحظات."
                        : describeDisconnectedState(backendState);
                return new RemoteAccessStatus(true, connected, false, null, dns, null, backendState, null, message);
            }
            String url = "https://" + dns;
            CommandResult serve = runTailscale("serve", "status");
            boolean enabled = serve.started() && serve.exitCode() == 0 && serve.output().contains(targetUrl);
            String qr = enabled ? qrDataUri(url) : null;
            return new RemoteAccessStatus(true, true, enabled, url, dns, qr, backendState, null,
                    enabled ? "الهاتف جاهز للاتصال." : "اضغط تفعيل ربط الهاتف مرة واحدة.");
        } catch (Exception ex) {
            return new RemoteAccessStatus(true, false, false, null, null, null, null, null,
                    "تعذر تحليل حالة Tailscale.");
        }
    }

    public RemoteAccessStatus connect() {
        RemoteAccessStatus before = status();
        if (!before.installed()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TAILSCALE_NOT_INSTALLED", "ثبّت Tailscale أولاً.");
        }
        if (before.connected()) return before;

        CommandResult result = runTailscaleWithTimeout(Duration.ofSeconds(10), "up", "--timeout=8s");
        String loginUrl = match(LOGIN_URL, result.output());
        RemoteAccessStatus after = status();
        if (after.connected()) return after;
        if (loginUrl != null) {
            return new RemoteAccessStatus(true, false, false, null, after.dnsName(), null,
                    after.backendState(), loginUrl, "يلزم تسجيل الدخول إلى Tailscale. افتح الرابط ثم عد واضغط إعادة الفحص.");
        }
        String detail = result.output().isBlank() ? after.message() : result.output();
        return new RemoteAccessStatus(true, false, false, null, after.dnsName(), null,
                after.backendState(), null, detail);
    }

    public RemoteAccessStatus enable() {
        RemoteAccessStatus before = status();
        if (!before.installed()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TAILSCALE_NOT_INSTALLED", "ثبّت Tailscale وسجل الدخول أولاً.");
        }
        if (!before.connected()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TAILSCALE_NOT_CONNECTED", "Tailscale غير متصل. استخدم زر اتصال بـ Tailscale أولاً.");
        }
        String targetUrl = effectiveTargetUrl();
        CommandResult result = runTailscale("serve", "--bg", "--yes", "--https=443", targetUrl);
        if (!result.started() || result.exitCode() != 0) {
            String detail = result.output().isBlank() ? "تعذر تشغيل Tailscale Serve." : result.output();
            throw new ApiException(HttpStatus.BAD_REQUEST, "TAILSCALE_SERVE_FAILED", detail);
        }
        RemoteAccessStatus after = status();
        if (!after.enabled()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TAILSCALE_SERVE_NOT_READY", "تم إرسال أمر التفعيل لكن الرابط لم يصبح جاهزًا بعد.");
        }
        return after;
    }

    private String describeDisconnectedState(String state) {
        if (state == null || state.isBlank()) return "Tailscale غير متصل. اضغط اتصال بـ Tailscale.";
        return switch (state.toLowerCase(Locale.ROOT)) {
            case "needslogin" -> "Tailscale يحتاج تسجيل دخول. اضغط اتصال بـ Tailscale للحصول على رابط الدخول.";
            case "stopped" -> "Tailscale متوقف. اضغط اتصال بـ Tailscale لتشغيله.";
            case "starting", "nocontrol" -> "Tailscale يحاول الاتصال. انتظر لحظات ثم أعد الفحص.";
            default -> "Tailscale غير متصل (" + state + "). اضغط اتصال بـ Tailscale.";
        };
    }

    private String effectiveTargetUrl() {
        if ("http://127.0.0.1:8080".equals(configuredTargetUrl) && portOpen(5173)) {
            return "http://127.0.0.1:5173";
        }
        return configuredTargetUrl;
    }

    private boolean portOpen(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 180);
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private String match(Pattern pattern, String input) {
        if (input == null) return null;
        var matcher = pattern.matcher(input);
        return matcher.find() ? matcher.group(1) : null;
    }

    private CommandResult runTailscale(String... args) {
        return runTailscaleWithTimeout(Duration.ofSeconds(12), args);
    }

    private CommandResult runTailscaleWithTimeout(Duration timeout, String... args) {
        String[] command = new String[args.length + 1];
        command[0] = tailscaleExecutable();
        System.arraycopy(args, 0, command, 1, args.length);
        return run(timeout, command);
    }

    private String tailscaleExecutable() {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("windows")) {
            String[] roots = {
                    System.getenv("ProgramFiles"),
                    System.getenv("ProgramW6432"),
                    System.getenv("ProgramFiles(x86)")
            };
            for (String root : roots) {
                if (root == null || root.isBlank()) continue;
                Path candidate = Path.of(root, "Tailscale", "tailscale.exe");
                if (Files.isRegularFile(candidate)) return candidate.toString();
            }
            Path standard = Path.of("C:\\Program Files\\Tailscale\\tailscale.exe");
            if (Files.isRegularFile(standard)) return standard.toString();
        }
        return "tailscale";
    }

    private CommandResult run(Duration timeout, String... command) {
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException ex) {
            return new CommandResult(false, -1, "");
        }
        try {
            boolean finished = process.waitFor(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
                return new CommandResult(true, -1, output.isBlank() ? "انتهت مهلة تنفيذ أمر Tailscale." : output);
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return new CommandResult(true, process.exitValue(), output);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new CommandResult(true, -1, "تعذر تنفيذ أمر Tailscale.");
        } catch (IOException ex) {
            return new CommandResult(true, -1, "تعذر قراءة ناتج أمر Tailscale.");
        }
    }

    private String qrDataUri(String value) throws Exception {
        var matrix = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 260, 260);
        StringBuilder svg = new StringBuilder("<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 260 260' shape-rendering='crispEdges'><rect width='260' height='260' fill='white'/>");
        for (int y = 0; y < matrix.getHeight(); y++) {
            for (int x = 0; x < matrix.getWidth(); x++) {
                if (matrix.get(x, y)) svg.append("<rect x='").append(x).append("' y='").append(y).append("' width='1' height='1' fill='black'/>");
            }
        }
        svg.append("</svg>");
        return "data:image/svg+xml;base64," + Base64.getEncoder().encodeToString(svg.toString().getBytes(StandardCharsets.UTF_8));
    }

    public record RemoteAccessStatus(boolean installed, boolean connected, boolean enabled, String url,
                                     String dnsName, String qrDataUri, String backendState, String loginUrl,
                                     String message) {}
    private record CommandResult(boolean started, int exitCode, String output) {}
}
