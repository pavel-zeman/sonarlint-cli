package cz.pavelzeman.sonarlint;

import cz.pavelzeman.sonarlint.reporter.ReporterType;
import cz.pavelzeman.sonarlint.reporter.Statistics;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.jar.Manifest;
import java.util.stream.Collectors;
import org.sonar.api.batch.fs.InputFile;
import org.sonar.api.batch.fs.InputFile.Type;
import org.sonarsource.sonarlint.core.ConfigurationService;
import org.sonarsource.sonarlint.core.ConnectionService;
import org.sonarsource.sonarlint.core.ServerFileExclusions;
import org.sonarsource.sonarlint.core.SonarQubeClientManager;
import org.sonarsource.sonarlint.core.analysis.AnalysisService;
import org.sonarsource.sonarlint.core.commons.SonarLintUserHome;
import org.sonarsource.sonarlint.core.commons.log.SonarLintLogger;
import org.sonarsource.sonarlint.core.commons.progress.SonarLintCancelMonitor;
import org.sonarsource.sonarlint.core.fs.ClientFileSystemService;
import org.sonarsource.sonarlint.core.plugin.commons.sonarapi.MapSettings;
import org.sonarsource.sonarlint.core.repository.rules.RulesRepository;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.config.binding.BindingConfigurationDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.config.scope.ConfigurationScopeDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.connection.common.TransientSonarCloudConnectionDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.connection.common.TransientSonarQubeConnectionDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.connection.config.SonarCloudConnectionConfigurationDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.connection.config.SonarQubeConnectionConfigurationDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.file.DidUpdateFileSystemParams;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.BackendCapability;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.ClientConstantInfoDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.HttpConfigurationDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.InitializeParams;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.SslConfigurationDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.initialize.TelemetryClientConstantAttributesDto;
import org.sonarsource.sonarlint.core.rpc.protocol.backend.log.LogLevel;
import org.sonarsource.sonarlint.core.rpc.protocol.common.ClientFileDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.Either;
import org.sonarsource.sonarlint.core.rpc.protocol.common.IssueSeverity;
import org.sonarsource.sonarlint.core.rpc.protocol.common.Language;
import org.sonarsource.sonarlint.core.rpc.protocol.common.SonarCloudRegion;
import org.sonarsource.sonarlint.core.rpc.protocol.common.TokenDto;
import org.sonarsource.sonarlint.core.rpc.protocol.common.UsernamePasswordDto;
import org.sonarsource.sonarlint.core.serverapi.exception.ForbiddenException;
import org.sonarsource.sonarlint.core.serverapi.exception.NotFoundException;
import org.sonarsource.sonarlint.core.spring.SpringApplicationContextInitializer;
import org.sonarsource.sonarlint.core.storage.StorageService;

@SuppressWarnings("java:S106") // This is a command line application, so using standard input/output is necessary
public class Main {

  /** Configuration scope ID used for the analysis. */
  private static final String CONFIGURATION_SCOPE_ID = "sonarLintCliConfigurationScope";

  /** Configuration read from input properties file. */
  private Configuration configuration;

  private SpringApplicationContextInitializer initializer;

  private SonarLintCliRpcClient client;

  private final List<ClientFileDto> inputFiles = new ArrayList<>();

  /** Exclusion filters from server and local configuration. */
  private ServerFileExclusions exclusionFilters;

  /** Blacklist of backend capabilities. It contains all items, which are not needed for CLI usage. */
  private static final Set<BackendCapability> disabledBackendCapabilities = Set.of(
      BackendCapability.EMBEDDED_SERVER,
      BackendCapability.PROMOTIONAL_CAMPAIGNS,
      BackendCapability.ISSUE_STREAMING,
      BackendCapability.TELEMETRY,
      BackendCapability.GESSIE_TELEMETRY,
      BackendCapability.MONITORING,
      BackendCapability.SMART_NOTIFICATIONS,
      BackendCapability.SERVER_SENT_EVENTS
  );

  /** Languages, which are not enabled in the backend. */
  private static final Set<Language> disabledLanguages = Set.of(
      // VBNET causes the analysis to fail due to missing Spring bean (this is caused by implementation of SLCORE-1898)
      Language.VBNET,
      // IPYTHON makes the backend load standalone analyzers even in connected mode. It downloads them (e.g. C/C++) in the background and the download fails, when the application is closed.
      // The backend takes IPYTHON rules only from embedded analyzers, which are not available in CLI, so there are no rules to lose.
      Language.IPYTHON
  );

  /**
   * Returns current version of the tool based on the MANIFEST.MF file.
   *
   * @return Current version.
   */
  private String getVersion() throws IOException {
    var manifestResource = getClass().getResourceAsStream("/META-INF/MANIFEST.MF");
    var version = "unknown";
    if (manifestResource != null) {
      var manifest = new Manifest(manifestResource);
      var attrs = manifest.getMainAttributes();
      var manifestVersion = attrs.getValue("Implementation-Version");
      if (manifestVersion != null) {
        version = manifestVersion;
      }
    }
    return version;
  }

  /**
   * Returns root directory used to store SonarLint data.
   *
   * @return SonarLint home.
   */
  private Path getSonarLintHome() {
    return Path.of(System.getProperty("user.home"), ".sonarlint-cli");
  }

  /**
   * Gets SonarCloud region based on the configured host URL. The logic considers just URL prefixes.
   *
   * @return SonarCloud region. If there is no region found, it throws an exception.
   */
  private SonarCloudRegion getSonarCloudRegion() {
    for (var region: org.sonarsource.sonarlint.core.SonarCloudRegion.values()) {
      if (configuration.host().startsWith(region.getProductionUri().toString())) {
        return SonarCloudRegion.valueOf(region.name());
      }
    }
    throw new SonarLintException("Invalid SonarCloud host URL: " + configuration.host());
  }

  /**
   * Returns connection ID. Currently, it is the same as the host URL.
   *
   * @return Connection ID.
   */
  private String getConnectionId() {
    return configuration.host();
  }

  /**
   * Creates a temporary trust store, which is deleted on application exit. It is a copy of the default trust store. If the default one does not exist, only the path is prepared
   * and the trust store itself is created by the engine.
   * <p>
   * The engine always stores accepted certificates to a trust store file. The default file ({@code ~/.sonarlint/ssl/truststore.p12}) is shared with IDEs, so a certificate accepted
   * without any check would be trusted also by the IDEs and by all following runs of this tool. The temporary file limits the trust to the current run.
   * Certificates from the default file are copied, so that they are still trusted without any warning.
   *
   * @return Path to the trust store.
   */
  @SuppressWarnings("java:S5443") // The file is just temporary, and it is deleted on application exit
  private Path createTemporaryTrustStore() throws IOException {
    var directory = Files.createTempDirectory("sonarlint-cli");
    var trustStore = directory.resolve("truststore.p12");
    // The deletion runs in the reverse order, so the directory is already empty, when it is deleted
    directory.toFile().deleteOnExit();
    trustStore.toFile().deleteOnExit();
    var defaultTrustStore = SonarLintUserHome.get().resolve("ssl/truststore.p12");
    if (Files.exists(defaultTrustStore)) {
      Files.copy(defaultTrustStore, trustStore);
    }
    return trustStore;
  }

  /**
   * Creates initialization parameters.
   *
   * @param trustServerCertificate whether to accept a server certificate, which is not trusted
   * @return Initialization parameters.
   */
  private InitializeParams createInitializeParams(boolean trustServerCertificate) throws IOException {
    var version = getVersion();
    var sonarQubeConnection = configuration.organization() == null ? new SonarQubeConnectionConfigurationDto(getConnectionId(), configuration.host(), true) : null;
    var sonarCloudConnection = configuration.organization() == null ? null : new SonarCloudConnectionConfigurationDto(getConnectionId(), configuration.organization(), getSonarCloudRegion(), true);
    var trustStore = trustServerCertificate ? createTemporaryTrustStore() : null;
    return new InitializeParams(
        new ClientConstantInfoDto("SonarLint CLI", "java"),
        new TelemetryClientConstantAttributesDto("sonarLintCli", "SonarLint CLI", version, version, null),
        new HttpConfigurationDto(
            new SslConfigurationDto(trustStore, null, null, null, null, null),
            null,
            null,
            null,
            null
        ),
        null,
        new HashSet<>(Arrays.stream(BackendCapability.values()).filter(c -> !disabledBackendCapabilities.contains(c)).toList()),
        getSonarLintHome().resolve("storage"),
        getSonarLintHome().resolve("work"),
        null,
        null,
        new HashSet<>(Arrays.stream(Language.values()).filter(lang -> !disabledLanguages.contains(lang)).toList()),
        null,
        null,
        sonarQubeConnection == null ? null : List.of(sonarQubeConnection),
        sonarCloudConnection == null ? null : List.of(sonarCloudConnection),
        null,
        null,
        false,
        null,
        false,
        null,
        LogLevel.TRACE
    );
  }

  /**
   * Reads configuration from given file.
   *
   * @param file file to read configuration from
   */
  private void parseConfiguration(String file) {
    var properties = new Properties();
    try (var inputStream = new FileInputStream(file)) {
      properties.load(inputStream);
    } catch (IOException e) {
      throw new SonarLintException("Error when reading configuration file", e);
    }
    configuration = Configuration.create(properties);
  }

  /**
   * Prepares exclusion filters based on server and local configuration. The engine always applies the filters from the server configuration again,
   * so the local configuration can only exclude additional files.
   */
  private void prepareExclusionFilters() {
    var storageService = initializer.getInitializedApplicationContext().getBean(StorageService.class);
    var analyzerStorage = storageService.connection(getConnectionId()).project(configuration.projectKey()).analyzerConfiguration();
    var analyzerConfig = analyzerStorage.read();
    var properties = new HashMap<>(analyzerConfig.getSettings());
    properties.putAll(configuration.otherProperties());
    var settings = new MapSettings(properties);
    exclusionFilters = new ServerFileExclusions(settings.asConfig());
    exclusionFilters.prepare();
  }

  /**
   * Gets list of input files to analyze based on configuration. The list is stored to {@link #inputFiles}.
   * This has to be run after project synchronization, because it uses exclusion filters from project configuration.
   */
  private void getInputFiles() {
    prepareExclusionFilters();

    for (var source : configuration.sources()) {
      addSource(source, Type.MAIN);
    }

    if (configuration.tests() != null) {
      for (var test : configuration.tests()) {
        addSource(test, Type.TEST);
      }
    }

    // Generate event, so that the analysis engine knows about the input files
    var fsService = initializer.getInitializedApplicationContext().getBean(ClientFileSystemService.class);
    fsService.didUpdateFileSystem(new DidUpdateFileSystemParams(inputFiles, Collections.emptyList(), Collections.emptyList()));
  }

  /**
   * Adds a configured source to {@link #inputFiles}. A directory is added with all its files.
   *
   * @param source path to a directory or to a single file, which is absolute or relative to the project base directory
   * @param type file type (source or test)
   */
  private void addSource(String source, InputFile.Type type) {
    var path = Path.of(configuration.projectBaseDir()).resolve(source);
    if (Files.isRegularFile(path)) {
      addFile(path, path.getParent(), type);
    } else {
      listFiles(path, path, type);
    }
  }

  /**
   * Lists all files in given root path recursively and adds them to {@link #inputFiles}, if they are accepted by exclusion filters.
   *
   * @param currentPath current directory
   * @param root root directory used to relativize file paths
   * @param type file type (source or test)
   */
  private void listFiles(Path currentPath, Path root, InputFile.Type type) {
    try (var pathStream = Files.list(currentPath)) {
      pathStream.forEach(path -> {
        if (Files.isDirectory(path)) {
          listFiles(path, root, type);
        } else {
          addFile(path, root, type);
        }
      });
    } catch (IOException e) {
      throw new SonarLintException("Error when getting list of files to analyze", e);
    }
  }

  /**
   * Adds given file to {@link #inputFiles}, if it is accepted by exclusion filters.
   *
   * @param path path to the file
   * @param root root directory used to relativize the file path
   * @param type file type (source or test)
   */
  private void addFile(Path path, Path root, InputFile.Type type) {
    var relativePath = root.relativize(path);
    if (exclusionFilters.accept(relativePath.toString(), type)) {
      inputFiles.add(new ClientFileDto(
          path.toUri(),
          relativePath,
          CONFIGURATION_SCOPE_ID,
          type == Type.TEST,
          null,
          path,
          null,
          null,
          true
      ));
    }
  }

  /**
   * Checks, whether the server is available and accepts the token. The engine does not report a failed synchronization, so without this check the tool would only wait for the timeout.
   */
  private void checkConnection() {
    Either<TokenDto, UsernamePasswordDto> credentials = Either.forLeft(new TokenDto(configuration.token()));
    Either<TransientSonarQubeConnectionDto, TransientSonarCloudConnectionDto> connection = configuration.organization() == null
        ? Either.forLeft(new TransientSonarQubeConnectionDto(configuration.host(), credentials))
        : Either.forRight(new TransientSonarCloudConnectionDto(configuration.organization(), credentials, getSonarCloudRegion()));
    var connectionService = initializer.getInitializedApplicationContext().getBean(ConnectionService.class);
    var response = connectionService.validateConnection(connection, new SonarLintCancelMonitor());
    if (!response.isSuccess()) {
      throw new SonarLintException("Error when connecting to " + configuration.host() + ": " + response.getMessage());
    }
  }

  /**
   * Checks, whether the project exists and the token is allowed to access it. The reason is the same as for {@link #checkConnection()}.
   */
  private void checkProject() {
    var clientManager = initializer.getInitializedApplicationContext().getBean(SonarQubeClientManager.class);
    try {
      // The synchronization also sends this request and fails without it, so the check never rejects a project, which could be synchronized
      clientManager.withActiveClient(getConnectionId(), serverApi -> serverApi.settings().getProjectSettings(configuration.projectKey(), new SonarLintCancelMonitor()));
    } catch (NotFoundException | ForbiddenException e) {
      throw new SonarLintException(
          "Error when accessing project " + configuration.projectKey() + " on " + configuration.host()
              + ": the project does not exist or the token is not allowed to access it. Check the property sonar.projectKey.",
          e
      );
    }
  }

  /**
   * Connects to SonarQube server and synchronizes configuration.
   *
   * @param trustServerCertificate whether to accept a server certificate, which is not trusted
   */
  private void synchronizeConfiguration(boolean trustServerCertificate) throws IOException, InterruptedException {
    var params = createInitializeParams(trustServerCertificate);
    initializer = new SpringApplicationContextInitializer(client, params);
    checkConnection();
    checkProject();
    var configurationService = initializer.getInitializedApplicationContext().getBean(ConfigurationService.class);
    var configurationScope = new ConfigurationScopeDto(
        CONFIGURATION_SCOPE_ID,
        null,
        true,
        CONFIGURATION_SCOPE_ID,
        new BindingConfigurationDto(getConnectionId(), configuration.projectKey(), true)
    );
    // Generate configuration add event to start synchronization
    configurationService.didAddConfigurationScopes(List.of(configurationScope));
    client.waitForConfigurationSynchronization();
  }

  /**
   * Runs project analysis.
   */
  private void analyze() {
    var analysisService = initializer.getInitializedApplicationContext().getBean(AnalysisService.class);
    var analysisId = analysisService.analyzeFullProject(CONFIGURATION_SCOPE_ID, false);
    client.waitForProgress(analysisId.toString());
  }

  /**
   * Gets name of the JAR file, that this class is running from.
   * @return JAR file name (during development, it can be also a directory, but when built, it is always a JAR file)
   */
  private String getJarName() {
    var file = new File(getClass().getProtectionDomain().getCodeSource().getLocation().getPath());
    return file.getName();
  }

  /**
   * Initializes SonarLint logging based on the configured log level.
   */
  private void initializeLogging() {
    var sonarLintLogger = SonarLintLogger.get();
    sonarLintLogger.setTarget(client);
    sonarLintLogger.setLevel(configuration.logLevel());
  }

  /**
   * Returns values of a command line option in the format used by the usage message.
   *
   * @param values all values of the option
   * @return Formatted values.
   */
  private String formatOptionValues(Enum<?>... values) {
    return Arrays.stream(values).map(value -> value.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining("|"));
  }

  /**
   * Parses command line arguments. If they are invalid, prints usage and exits.
   *
   * @param args command line arguments
   * @return Parsed arguments.
   */
  private CommandLineArguments parseArguments(String... args) {
    CommandLineArguments result = null;
    try {
      result = CommandLineArguments.parse(System.getenv(), args);
    } catch (IllegalArgumentException e) {
      System.err.println(e.getMessage());
      System.err.printf(
          "Usage: java -jar %s [%s<%s>] [%s<path to output file>] [%s<%s>] [%s] <path to sonar-project.properties>%n",
          getJarName(),
          CommandLineArguments.REPORTER_OPTION,
          formatOptionValues(ReporterType.values()),
          CommandLineArguments.OUTPUT_OPTION,
          CommandLineArguments.FAIL_ON_OPTION,
          formatOptionValues(IssueSeverity.values()),
          CommandLineArguments.TRUST_SERVER_CERTIFICATE_OPTION
      );
      System.exit(ExitCode.ERROR);
    }
    return result;
  }

  /**
   * Checks, whether there are issues, which should cause the tool to fail.
   *
   * @param statistics statistics used to count the issues
   * @param failOnSeverity minimum severity of such issues or {@code null}, if the issues do not influence the result
   * @return Exit code.
   */
  private int checkIssues(Statistics statistics, IssueSeverity failOnSeverity) {
    var exitCode = ExitCode.SUCCESS;
    if (failOnSeverity != null) {
      var count = statistics.countIssues(client.getIssues(), failOnSeverity);
      if (count > 0) {
        System.err.printf("Failed, number of issues with severity %s or higher: %d%n", failOnSeverity, count);
        exitCode = ExitCode.ISSUES;
      }
    }
    return exitCode;
  }

  /**
   * Runs the tool.
   *
   * @param args command line arguments
   * @return Exit code.
   */
  private int run(String... args) throws Exception {
    var arguments = parseArguments(args);
    var reportWriter = new ReportWriter(arguments.outputFile(), System.out);
    // Standard output must contain only the report. Logs go to standard error output (see logback.xml), but libraries can also write to standard output directly, so it is redirected.
    System.setOut(System.err);
    parseConfiguration(arguments.configurationFile());
    client = new SonarLintCliRpcClient(configuration.projectBaseDir(), configuration.token(), configuration.otherProperties(), arguments.trustServerCertificate());
    initializeLogging();
    synchronizeConfiguration(arguments.trustServerCertificate());
    getInputFiles();
    analyze();
    var rulesRepository = initializer.getInitializedApplicationContext().getBean(RulesRepository.class);
    reportWriter.write(output -> arguments.reporterType().createReporter(rulesRepository, configuration, output).reportIssues(client.getIssues()));
    initializer.close();
    // Standard output is reserved for the report. The statistics are printed after closing the engine, so that they are not followed by its logs.
    var statistics = new Statistics(rulesRepository, configuration, System.err);
    statistics.reportIssues(client.getIssues());
    return checkIssues(statistics, arguments.failOnSeverity());
  }

  @SuppressWarnings("java:S4507") // Stacktrace is printed intentionally to show error details
  public static void main(String... args) {
    var exitCode = ExitCode.ERROR;
    try {
      exitCode = new Main().run(args);
    } catch (Exception e) {
      // We need to catch any exception, so that we can explicitly terminate the application (without termination, the engine keeps running in the background)
      //noinspection CallToPrintStackTrace we need to print stack trace manually before exiting
      e.printStackTrace();
    }
    // The engine sometimes keeps running in a separate thread, so we have to force exit here
    System.exit(exitCode);
  }

  /**
   * Exit codes of the tool.
   */
  private static class ExitCode {

    public static final int SUCCESS = 0;

    public static final int ERROR = 1;

    /** The analysis was successful, but there are issues with the severity given by {@link CommandLineArguments#FAIL_ON_OPTION} or higher. */
    public static final int ISSUES = 2;
  }
}
