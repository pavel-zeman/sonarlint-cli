package cz.pavelzeman.sonarlint.reporter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReporterTypeTest {

  @ParameterizedTest
  @EnumSource
  void getByName(ReporterType type) {
    assertEquals(type, ReporterType.getByName(type.name()));
    assertEquals(type, ReporterType.getByName(type.name().toLowerCase(Locale.ROOT)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "xml", " json"})
  void getByNameInvalid(String name) {
    var exception = assertThrows(IllegalArgumentException.class, () -> ReporterType.getByName(name));
    assertEquals("Invalid reporter: " + name, exception.getMessage());
  }

  @Test
  void createReporter() {
    assertInstanceOf(Json.class, createReporter(ReporterType.JSON));
    assertInstanceOf(TeamCity.class, createReporter(ReporterType.TEAMCITY));
  }

  private Reporter createReporter(ReporterType type) {
    return type.createReporter(ReporterTestHelper.createRulesRepository(), ReporterTestHelper.CONFIGURATION, System.out);
  }
}
