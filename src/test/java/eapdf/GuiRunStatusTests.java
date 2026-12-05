package eapdf;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GuiRunStatusTests {
  @ParameterizedTest
  @CsvSource({
      "0, false, false, FINISHED",
      "0, false, true, SOURCE_EXCEPTIONS",
      "0, true, false, FINISHED",
      "0, true, true, SOURCE_EXCEPTIONS",
      "1, false, false, FAILED",
      "2, false, true, FAILED",
      "143, true, false, STOPPED",
      "143, true, true, STOPPED"
  })
  void preservesCompletionStatus(int exitCode, boolean stopRequested, boolean incompleteSource,
                                 EapdfGui.RunStatus expected) {
    assertEquals(expected, EapdfGui.RunStatus.fromExitCode(exitCode, stopRequested, incompleteSource));
  }
}
