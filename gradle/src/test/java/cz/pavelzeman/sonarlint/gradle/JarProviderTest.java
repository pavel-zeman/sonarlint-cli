package cz.pavelzeman.sonarlint.gradle;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

class JarProviderTest {

  private static final String VERSION = "1.2.3";

  private static final String JAR_NAME = "sonarlint-cli-1.2.3.jar";

  private static final byte[] CONTENT = "content of the JAR file".getBytes(StandardCharsets.UTF_8);

  @TempDir
  private Path homeDirectory;

  private Path cacheDirectory;

  private HttpServer server;

  private final AtomicInteger requestCount = new AtomicInteger();

  private byte[] response = CONTENT;

  /** Action executed by the server before it sends the response. */
  private Executable beforeResponse = () -> {
  };

  @BeforeEach
  void setUp() throws IOException {
    cacheDirectory = homeDirectory.resolve(".sonarlint-cli/dist/" + VERSION);
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/version/" + VERSION + "/" + JAR_NAME, exchange -> {
      requestCount.incrementAndGet();
      assertDoesNotThrow(beforeResponse);
      exchange.sendResponseHeaders(200, response.length);
      try (var output = exchange.getResponseBody()) {
        output.write(response);
      }
    });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void getJar() throws Exception {
    assertEquals(cacheDirectory.resolve(JAR_NAME), createProvider(false).getJar());
    assertCached();
    createProvider(false).getJar();
    assertEquals(1, requestCount.get());
    // The cached file is used also in the offline mode
    assertEquals(cacheDirectory.resolve(JAR_NAME), createProvider(true).getJar());
  }

  @Test
  void getJarWithDamagedCache() throws Exception {
    Files.createDirectories(cacheDirectory);
    Files.writeString(cacheDirectory.resolve(JAR_NAME), "damaged");
    createProvider(false).getJar();
    assertCached();
  }

  @Test
  void getJarWithIncorrectChecksum() throws Exception {
    response = "incorrect".getBytes(StandardCharsets.UTF_8);
    var exception = assertThrows(GradleException.class, () -> createProvider(false).getJar());
    assertEquals("The checksum of the downloaded file is not correct", exception.getCause().getMessage());
    assertEquals(List.of(), listCachedFiles());
  }

  @Test
  void getJarWithHttpError() throws Exception {
    var url = getUrl() + "/missing";
    var provider = new JarProvider(createRelease(), homeDirectory, url, false);
    var exception = assertThrows(GradleException.class, provider::getJar);
    assertTrue(exception.getMessage().startsWith("Error when downloading " + url + "/version/" + VERSION + "/" + JAR_NAME), exception.getMessage());
    assertTrue(exception.getMessage().contains(JarProvider.BASE_URL_VARIABLE), exception.getMessage());
    assertTrue(exception.getMessage().contains(JarProvider.JAR_VARIABLE), exception.getMessage());
    assertEquals("Unexpected HTTP status 404", exception.getCause().getMessage());
    assertEquals(List.of(), listCachedFiles());
  }

  @Test
  void getJarInParallel() throws Exception {
    Callable<Path> task = () -> createProvider(false).getJar();
    var executor = Executors.newFixedThreadPool(4);
    try {
      for (var future : executor.invokeAll(Collections.nCopies(4, task))) {
        assertEquals(cacheDirectory.resolve(JAR_NAME), future.get());
      }
    } finally {
      executor.shutdown();
    }
    assertCached();
  }

  @Test
  void getJarStoredByParallelRun() throws Exception {
    var file = cacheDirectory.resolve(JAR_NAME);
    var time = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
    beforeResponse = () -> {
      Files.write(file, CONTENT);
      Files.setLastModifiedTime(file, time);
    };
    createProvider(false).getJar();
    assertCached();
    // The parallel run can already use the file, so its replacement would make the run fail on Windows
    assertEquals(time, Files.getLastModifiedTime(file));
  }

  @Test
  void getJarOffline() throws Exception {
    var provider = createProvider(true);
    var exception = assertThrows(GradleException.class, provider::getJar);
    assertTrue(exception.getMessage().contains("offline mode"), exception.getMessage());
    assertEquals(0, requestCount.get());
  }

  private String getUrl() {
    return "http://localhost:" + server.getAddress().getPort();
  }

  private JarProvider createProvider(boolean offline) throws Exception {
    return new JarProvider(createRelease(), homeDirectory, getUrl(), offline);
  }

  private Release createRelease() throws Exception {
    return new Release(VERSION, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(CONTENT)));
  }

  private void assertCached() throws IOException {
    // There are no temporary files left
    assertEquals(List.of(JAR_NAME), listCachedFiles());
    assertArrayEquals(CONTENT, Files.readAllBytes(cacheDirectory.resolve(JAR_NAME)));
  }

  private List<String> listCachedFiles() throws IOException {
    try (var files = Files.list(cacheDirectory)) {
      return files.map(file -> file.getFileName().toString()).toList();
    }
  }
}
