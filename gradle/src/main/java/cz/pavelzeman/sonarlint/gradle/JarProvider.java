package cz.pavelzeman.sonarlint.gradle;

import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.UUID;
import org.gradle.api.GradleException;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;

/**
 * Provides the JAR file of the tool. The file is downloaded only once and stored in the cache, which is shared with the npm package.
 */
public class JarProvider {

  public static final String JAR_VARIABLE = "SONARLINT_CLI_JAR";

  public static final String BASE_URL_VARIABLE = "SONARLINT_CLI_BASE_URL";

  public static final String DEFAULT_BASE_URL = "https://github.com/pavel-zeman/sonarlint-cli/releases/download";

  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(30);

  private static final Logger logger = Logging.getLogger(JarProvider.class);

  private final Release release;

  private final Path homeDirectory;

  private final String baseUrl;

  private final boolean offline;

  /**
   * Creates an instance.
   *
   * @param release release to download
   * @param homeDirectory home directory of the user, which contains the cache
   * @param baseUrl URL of the directory with all releases
   * @param offline whether only the cache can be used
   */
  public JarProvider(Release release, Path homeDirectory, String baseUrl, boolean offline) {
    this.release = release;
    this.homeDirectory = homeDirectory;
    this.baseUrl = baseUrl;
    this.offline = offline;
  }

  /**
   * Returns the JAR file. If it is not in the cache, it is downloaded.
   *
   * @return path to the JAR file
   * @throws GradleException when the file cannot be downloaded or its checksum is not correct
   */
  public Path getJar() {
    var fileName = "sonarlint-cli-" + release.version() + ".jar";
    var file = homeDirectory.resolve(".sonarlint-cli").resolve("dist").resolve(release.version()).resolve(fileName);
    try {
      if (!isValid(file)) {
        download(baseUrl + "/version/" + release.version() + "/" + fileName, file);
      }
    } catch (IOException e) {
      throw new GradleException("Error when reading " + file, e);
    }
    return file;
  }

  private boolean isValid(Path file) throws IOException {
    return Files.exists(file) && calculateChecksum(file).equals(release.sha256());
  }

  private String calculateChecksum(Path file) throws IOException {
    try (var input = new DigestInputStream(Files.newInputStream(file), MessageDigest.getInstance("SHA-256"))) {
      input.transferTo(OutputStream.nullOutputStream());
      return HexFormat.of().formatHex(input.getMessageDigest().digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("Each Java must support SHA-256", e);
    }
  }

  /**
   * Downloads the JAR file to the cache. The cache never contains an incomplete file, because the file is moved there only after a successful check.
   */
  private void download(String url, Path file) {
    if (offline) {
      throw new GradleException("The file " + file + " does not exist and it cannot be downloaded in the offline mode");
    }
    logger.lifecycle("Downloading {}", url);
    // The name is unique, so that parallel runs do not write to the same file
    var temporaryFile = file.resolveSibling(file.getFileName() + "." + UUID.randomUUID() + ".tmp");
    try {
      Files.createDirectories(file.getParent());
      try {
        downloadToFile(url, temporaryFile);
        if (!isValid(temporaryFile)) {
          throw new IOException("The checksum of the downloaded file is not correct");
        }
        moveToCache(temporaryFile, file);
      } finally {
        Files.deleteIfExists(temporaryFile);
      }
    } catch (IOException e) {
      // The access to the internet is often limited for Java, although it works for other programs
      throw new GradleException("Error when downloading " + url + ". If this computer cannot access the URL, copy the file to " + file
          + ", or use the environment variables " + BASE_URL_VARIABLE + " (URL of a mirror) or " + JAR_VARIABLE + " (path to the file).", e);
    }
  }

  private void downloadToFile(String url, Path file) throws IOException {
    // The client uses the default proxy selector, so it respects the proxy configured by Gradle properties
    var client = HttpClient.newBuilder().followRedirects(Redirect.NORMAL).connectTimeout(CONNECT_TIMEOUT).build();
    try {
      var response = client.send(HttpRequest.newBuilder(URI.create(url)).build(), BodyHandlers.ofFile(file));
      if (response.statusCode() != 200) {
        throw new IOException("Unexpected HTTP status " + response.statusCode());
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new GradleException("The download was interrupted", e);
    }
  }

  private void moveToCache(Path temporaryFile, Path file) throws IOException {
    // A parallel run could have stored the file during the download. On Windows, the replacement of the file would break a run, which is just starting Java with it.
    if (!isValid(file)) {
      try {
        Files.move(temporaryFile, file, StandardCopyOption.ATOMIC_MOVE);
      } catch (IOException e) {
        // Windows does not replace a file, which is already used by a parallel run
        if (!isValid(file)) {
          throw e;
        }
      }
    }
  }
}
