package cz.pavelzeman.sonarlint.gradle;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ReleaseTest {

  @Test
  void load() {
    var release = Release.load();
    // The build replaces the placeholders in the resource
    assertTrue(release.version().matches("\\d+\\.\\d+\\.\\d+"), release.version());
    assertTrue(release.sha256().matches("([0-9a-f]{64})?"), release.sha256());
  }
}
