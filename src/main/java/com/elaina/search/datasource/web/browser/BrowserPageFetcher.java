package com.elaina.search.datasource.web.browser;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

import com.elaina.search.config.search.CrawlerProperties;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

/**
 * 使用本机 Chrome 或 Edge 渲染页面，执行 JavaScript 并处理常规挑战页。
 *
 * @author elaina
 */
@Component
@Slf4j
public class BrowserPageFetcher {

    private final CrawlerProperties crawlerProperties;

    private final CrawlerProperties.Browser browser;

    private final BrowserProxyPool proxyPool;

    private final String chromePath;

    private final Path profileRoot;

    private final Semaphore browserSlots;

    private final long minFreeMemoryBytes;

    private final long acquireTimeoutMillis;

    private final ThreadLocal<Boolean> lastChallenge = ThreadLocal.withInitial(() -> false);

    public BrowserPageFetcher(CrawlerProperties crawlerProperties, BrowserProxyPool proxyPool) {
        this.crawlerProperties = crawlerProperties;
        this.browser = crawlerProperties.getBrowser();
        this.proxyPool = proxyPool;
        this.chromePath = resolveChromePath(browser.getChromePath());
        this.profileRoot = resolveProfileRoot(browser.getProfileDir());
        this.browserSlots = new Semaphore(Math.max(0, browser.getMaxConcurrent()), true);
        this.minFreeMemoryBytes = Math.max(0, browser.getMinFreeMemoryMb()) * 1024L * 1024L;
        this.acquireTimeoutMillis = Math.max(100L, browser.getAcquireTimeoutMillis());
        if (browser.isEnabled()) {
            if (chromePath == null) {
                log.warn("browser fetch enabled but Chrome not found, fallback to HTTP");
            } else {
                log.info("browser fetch enabled, chrome={}, proxies={}, profileRoot={}, headlessFlag={}",
                        chromePath, proxyPool.size(), profileRoot, browser.getHeadlessFlag());
            }
        }
    }

    public boolean available() {
        return browser.isEnabled() && chromePath != null;
    }

    public String chromePath() {
        return chromePath;
    }

    public Path profileRoot() {
        return profileRoot;
    }

    public CrawlerProperties.Browser browserOptions() {
        return browser;
    }

    public String fetchHtml(String url) {
        return fetchHtml(url, null, null);
    }

    public String fetchHtml(String url, List<String> ignoreSelectors, List<String> ignoreText) {
        Document document = fetch(url, ignoreSelectors, ignoreText);
        return document == null ? null : document.outerHtml();
    }

    public boolean tryAcquireBrowserSlot() {
        if (browser.getMaxConcurrent() <= 0) {
            log.warn("browser disabled by max-concurrent=0");
            return false;
        }
        long available = availableMemoryBytes();
        if (available < minFreeMemoryBytes) {
            log.warn("browser skipped, low memory, availableMb={}, requiredMb={}",
                    available / 1024 / 1024, minFreeMemoryBytes / 1024 / 1024);
            return false;
        }
        try {
            boolean acquired = browserSlots.tryAcquire(acquireTimeoutMillis, TimeUnit.MILLISECONDS);
            if (!acquired) {
                log.warn("browser skipped, all {} slots busy", browser.getMaxConcurrent());
            }
            return acquired;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public void releaseBrowserSlot() {
        browserSlots.release();
    }

    public boolean wasLastChallenge() {
        return Boolean.TRUE.equals(lastChallenge.get());
    }

    public Document fetch(String url) {
        return fetch(url, null, null);
    }

    public Document fetch(String url, List<String> ignoreSelectors, List<String> ignoreText) {
        lastChallenge.set(false);
        if (!available()) {
            return null;
        }
        if (!tryAcquireBrowserSlot()) {
            return null;
        }
        try {
            int attempts = proxyPool.size() > 1
                    ? Math.min(Math.max(1, browser.getMaxAttempts()), proxyPool.size()) : 1;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                String proxy = resolveProxy();
                Document document = fetchOnce(url, proxy, ignoreSelectors, ignoreText);
                if (document != null) {
                    return document;
                }
                log.warn("browser fetch attempt failed, attempt={}/{}, host={}, proxy={}",
                        attempt, attempts, safeHost(url), maskProxy(proxy));
            }
            return null;
        } finally {
            releaseBrowserSlot();
        }
    }

    private long availableMemoryBytes() {
        Runtime runtime = Runtime.getRuntime();
        long heapHeadroom = runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory());
        return chooseAvailableMemory(cgroupAvailableMemory(), systemFreeMemoryBytes(), heapHeadroom);
    }

    /**
     * 选择“可用内存”的判定口径。
     *
     * Linux 容器里用 cgroup 限额；Windows 和 macOS 没有 cgroup，必须用系统空闲内存。
     * 早期实现退回到 JVM 堆余量，但桌面版 `-Xmx160m` 时堆余量永远小于 256MB 的阈值，
     * 结果浏览器抓取被永久跳过，需要渲染的源（AGE、GiriGiriLove）就搜不出任何结果。
     */
    static long chooseAvailableMemory(Long cgroupAvailable, long systemFreeBytes, long heapHeadroomBytes) {
        if (cgroupAvailable != null) {
            return cgroupAvailable;
        }
        if (systemFreeBytes > 0) {
            return systemFreeBytes;
        }
        return Math.max(0, heapHeadroomBytes);
    }

    /** 系统空闲内存；精简 JRE 不提供扩展信息时返回 -1。 */
    private long systemFreeMemoryBytes() {
        try {
            java.lang.management.OperatingSystemMXBean bean = ManagementFactory.getOperatingSystemMXBean();
            if (bean instanceof com.sun.management.OperatingSystemMXBean extended) {
                return extended.getFreeMemorySize();
            }
        } catch (RuntimeException ignored) {
            // 取不到就退回堆余量，避免因为统计信息缺失而阻断抓取
        }
        return -1;
    }

    private Long cgroupAvailableMemory() {
        try {
            Path current = Path.of("/sys/fs/cgroup/memory.current");
            Path max = Path.of("/sys/fs/cgroup/memory.max");
            if (!Files.isReadable(current) || !Files.isReadable(max)) {
                return null;
            }
            String maxValue = Files.readString(max).trim();
            if ("max".equalsIgnoreCase(maxValue)) {
                return null;
            }
            long limit = Long.parseLong(maxValue);
            long used = Long.parseLong(Files.readString(current).trim());
            return Math.max(0L, limit - used);
        } catch (RuntimeException | IOException e) {
            return null;
        }
    }

    private Document rejectChallenge(Document document, List<String> ignoreSelectors,
                                     List<String> ignoreText) {
        if (document == null) {
            return null;
        }
        if (BrowserChallengeDetector.isChallenge(document, ignoreSelectors, ignoreText)) {
            lastChallenge.set(true);
            log.warn("browser challenge page detected, host={}", safeHost(document.location()));
            return null;
        }
        return document;
    }

    private Document fetchOnce(String url, String proxy, List<String> ignoreSelectors,
                               List<String> ignoreText) {
        Path workDir = null;
        ProfileLease profileLease = null;
        Process process = null;
        // 直连列表里的站点（默认包含 agedm.io）必须明确关闭浏览器代理。
        // 只传 --proxy-bypass-list 在“未显式指定代理、浏览器改用系统代理”时不生效，
        // 会表现为搜索页被代理节点返回 502。
        boolean direct = shouldBypassProxy(url);
        try {
            if (browser.getRemoteDebuggingUrl() != null
                    && !browser.getRemoteDebuggingUrl().isBlank()) {
                Document rendered = CdpPageFetcher.fetchRemote(
                        browser.getRemoteDebuggingUrl(), url, browser.getTimeoutMillis());
                return rejectChallenge(rendered, ignoreSelectors, ignoreText);
            }
            workDir = Files.createTempDirectory("nexus-chrome-");
            Path output = workDir.resolve("page.html");
            profileLease = acquireProfile(url, workDir);
            if (browser.getHeadlessFlag() == null || browser.getHeadlessFlag().isBlank()) {
                Document rendered = CdpPageFetcher.fetch(chromePath, url,
                        direct ? null : proxy, direct,
                        profileLease.profile(), browser, browser.getTimeoutMillis());
                return rejectChallenge(rendered, ignoreSelectors, ignoreText);
            }
            Path stealthExtension = createStealthExtension(workDir);

            List<String> command = new ArrayList<>();
            command.add(chromePath);
            if (browser.getHeadlessFlag() != null && !browser.getHeadlessFlag().isBlank()) {
                command.add(browser.getHeadlessFlag());
            }
            command.add("--disable-gpu");
            command.add("--no-sandbox");
            command.add("--disable-dev-shm-usage");
            command.add("--disable-blink-features=AutomationControlled");
            command.add("--disable-features=AutomationControlled,IsolateOrigins,site-per-process");
            command.add("--exclude-switches=enable-automation");
            command.add("--disable-infobars");
            command.add("--mute-audio");
            command.add("--window-size=1365,900");
            command.add("--no-first-run");
            command.add("--no-default-browser-check");
            command.add("--user-data-dir=" + profileLease.profile());
            command.add("--lang=" + browser.getLanguage());
            command.add("--disable-extensions-except=" + stealthExtension);
            command.add("--load-extension=" + stealthExtension);
            command.add("--user-agent=" + crawlerProperties.getUserAgent());
            if (direct) {
                command.add("--no-proxy-server");
            } else {
                if (proxy != null && !proxy.isBlank()) {
                    command.add("--proxy-server=" + proxy);
                }
                if (browser.getProxyBypassList() != null
                        && !browser.getProxyBypassList().isBlank()) {
                    command.add("--proxy-bypass-list=" + browser.getProxyBypassList());
                }
            }
            command.add("--virtual-time-budget=" + browser.getVirtualTimeBudgetMillis());
            command.add("--dump-dom");
            command.add(url);

            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectOutput(output.toFile());
            builder.redirectError(ProcessBuilder.Redirect.DISCARD);
            process = builder.start();
            boolean finished = process.waitFor(browser.getTimeoutMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                log.warn("browser fetch timeout, host={}", safeHost(url));
                return null;
            }
            int exit = process.exitValue();
            if (exit != 0) {
                log.warn("browser fetch exit={}, host={}", exit, safeHost(url));
                return null;
            }
            if (!Files.exists(output) || Files.size(output) == 0) {
                log.warn("browser fetch empty page, host={}", safeHost(url));
                return null;
            }
            byte[] bytes;
            try (InputStream in = Files.newInputStream(output)) {
                bytes = in.readNBytes(crawlerProperties.getMaxBodySize());
            }
            Document document = Jsoup.parse(new String(bytes, StandardCharsets.UTF_8), url);
            return rejectChallenge(document, ignoreSelectors, ignoreText);
        } catch (IOException e) {
            log.warn("browser fetch failed, host={}, reason={}", safeHost(url), e.getMessage());
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("browser fetch interrupted, host={}", safeHost(url));
            return null;
        } catch (RuntimeException e) {
            log.warn("browser fetch runtime failure, host={}, reason={}",
                    safeHost(url), e.getClass().getSimpleName());
            return null;
        } finally {
            if (process != null && process.isAlive()) {
                ProcessHandle handle = process.toHandle();
                handle.descendants().forEach(ProcessHandle::destroyForcibly);
                handle.destroyForcibly();
            }
            releaseProfile(profileLease);
            deleteQuietly(workDir);
        }
    }

    private Path createStealthExtension(Path workDir) throws IOException {
        Path extension = workDir.resolve("stealth-extension");
        Files.createDirectories(extension);
        String manifest = """
                {
                  "manifest_version": 3,
                  "name": "nexus-stealth",
                  "version": "1.0.0",
                  "content_scripts": [
                    {
                      "matches": ["<all_urls>"],
                      "js": ["stealth.js"],
                      "run_at": "document_start",
                      "all_frames": true
                    }
                  ]
                }
                """;
        String script = """
                (() => {
                  try {
                    Object.defineProperty(Navigator.prototype, 'webdriver', {
                      get: () => undefined,
                      configurable: true
                    });
                  } catch (e) {}
                  try {
                    Object.defineProperty(navigator, 'languages', {
                      get: () => ['zh-CN', 'zh'],
                      configurable: true
                    });
                  } catch (e) {}
                  try {
                    Object.defineProperty(navigator, 'plugins', {
                      get: () => [1, 2, 3, 4, 5],
                      configurable: true
                    });
                  } catch (e) {}
                  try {
                    window.chrome = window.chrome || { runtime: {} };
                  } catch (e) {}
                })();
                """;
        Files.writeString(extension.resolve("manifest.json"), manifest, StandardCharsets.UTF_8);
        Files.writeString(extension.resolve("stealth.js"), script, StandardCharsets.UTF_8);
        return extension;
    }

    private ProfileLease acquireProfile(String url, Path workDir) throws IOException {
        if (!browser.isPersistentProfile()) {
            Path profile = workDir.resolve("profile");
            Files.createDirectories(profile);
            return new ProfileLease(profile, null, null);
        }
        Path profile = profileRoot.resolve(safeHost(url));
        Files.createDirectories(profile);
        Path lockFile = profile.resolve(".nexus.lock");
        FileChannel channel = FileChannel.open(lockFile,
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null;
        }
        if (lock == null) {
            channel.close();
            Path fallback = workDir.resolve("profile");
            Files.createDirectories(fallback);
            log.debug("browser profile busy, use ephemeral profile, host={}", safeHost(url));
            return new ProfileLease(fallback, null, null);
        }
        return new ProfileLease(profile, channel, lock);
    }

    private void releaseProfile(ProfileLease lease) {
        if (lease == null || lease.lock() == null) {
            return;
        }
        try {
            lease.lock().release();
        } catch (IOException e) {
            log.debug("release browser profile lock failed, reason={}", e.getMessage());
        }
        try {
            lease.channel().close();
        } catch (IOException e) {
            log.debug("close browser profile channel failed, reason={}", e.getMessage());
        }
    }

    /**
     * 判断当前页面是否必须绕过代理。
     *
     * 支持 `example.com`、`*.example.com`、`*example.com` 和 `<local>`。
     */
    private boolean shouldBypassProxy(String url) {
        String list = browser.getProxyBypassList();
        if (list == null || list.isBlank()) {
            return false;
        }
        String host;
        try {
            host = URI.create(url).getHost();
        } catch (RuntimeException e) {
            return false;
        }
        if (host == null || host.isBlank()) {
            return false;
        }
        String normalized = host.toLowerCase(Locale.ROOT);
        for (String raw : list.split("[;,]")) {
            String pattern = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (pattern.isEmpty()) {
                continue;
            }
            if ("<local>".equals(pattern)) {
                if (!normalized.contains(".")) {
                    return true;
                }
                continue;
            }
            String suffix = pattern.replaceFirst("^\\*\\.?", "");
            if (suffix.isEmpty()) {
                continue;
            }
            if (normalized.equals(suffix) || normalized.endsWith("." + suffix)) {
                return true;
            }
        }
        return false;
    }

    private String resolveProxy() {
        String proxy = proxyPool.next();
        if (proxy == null || proxy.isBlank()) {
            proxy = browser.getProxyServer();
        }
        if (proxy == null || proxy.isBlank()) {
            proxy = firstNonBlank(System.getenv("HTTPS_PROXY"), System.getenv("HTTP_PROXY"),
                    System.getenv("https_proxy"), System.getenv("http_proxy"));
        }
        return proxy;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String resolveChromePath(String configured) {
        if (configured != null && !configured.isBlank()) {
            try {
                if (Files.isExecutable(Path.of(configured))) {
                    return configured;
                }
            } catch (RuntimeException ignored) {
                log.warn("configured chrome path is invalid");
            }
        }
        if (!browser.isAutoDetect()) {
            return null;
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        List<String> candidates = new ArrayList<>();
        if (os.contains("win")) {
            String programFiles = System.getenv("PROGRAMFILES");
            String programFilesX86 = System.getenv("PROGRAMFILES(X86)");
            String localAppData = System.getenv("LOCALAPPDATA");
            if (programFiles != null) {
                candidates.add(programFiles + "\\Google\\Chrome\\Application\\chrome.exe");
                candidates.add(programFiles + "\\Microsoft\\Edge\\Application\\msedge.exe");
            }
            if (programFilesX86 != null) {
                candidates.add(programFilesX86 + "\\Google\\Chrome\\Application\\chrome.exe");
                candidates.add(programFilesX86 + "\\Microsoft\\Edge\\Application\\msedge.exe");
            }
            if (localAppData != null) {
                candidates.add(localAppData + "\\Google\\Chrome\\Application\\chrome.exe");
            }
        } else if (os.contains("mac")) {
            candidates.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
            candidates.add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
        } else {
            candidates.add("/usr/bin/google-chrome");
            candidates.add("/usr/bin/google-chrome-stable");
            candidates.add("/usr/bin/chromium");
            candidates.add("/usr/bin/chromium-browser");
        }
        for (String candidate : candidates) {
            Path path = Path.of(candidate);
            if (Files.isExecutable(path)) {
                return candidate;
            }
        }
        return null;
    }

    private Path resolveProfileRoot(String configured) {
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured);
        }
        return Path.of(System.getProperty("user.home"), ".nexus", "browser-profiles");
    }

    private void deleteQuietly(Path dir) {
        if (dir == null) {
            return;
        }
        try (var paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    log.debug("delete browser temp path failed");
                }
            });
        } catch (IOException e) {
            log.debug("cleanup browser temp dir failed, dir={}", dir);
        }
    }

    private String maskProxy(String proxy) {
        if (proxy == null || proxy.isBlank()) {
            return "direct";
        }
        try {
            URI uri = URI.create(proxy.contains("://") ? proxy : "http://" + proxy);
            String host = uri.getHost();
            int port = uri.getPort();
            return host == null ? "proxy" : host + (port > 0 ? ":" + port : "");
        } catch (RuntimeException e) {
            return "proxy";
        }
    }

    private String safeHost(String url) {
        try {
            String host = java.net.URI.create(url).getHost();
            return host == null ? "unknown" : host.replaceAll("[^a-zA-Z0-9.-]", "_");
        } catch (RuntimeException e) {
            return "invalid";
        }
    }

    private record ProfileLease(Path profile, FileChannel channel, FileLock lock) {
    }
}
