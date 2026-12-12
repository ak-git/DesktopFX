package com.ak.rsm2;

import com.ak.util.Metrics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.function.DoubleUnaryOperator;
import java.util.stream.DoubleStream;

import static java.lang.StrictMath.log;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.byLessThan;

class FitnessProviderTest {
  @Nested
  class DiffTest {

    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        30.971, 31.278, 61.860, 62.479, 10.0, -0.05
        """)
    void dataErrorNorm(double rBefore1, double rAfter1, double rBefore2, double rAfter2, double smm, double hDiff) {
      DoubleUnaryOperator d1 = emm -> {
        ElectrodeSystem.Tetrapolar system = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity = Resistivity.of(system);
        TetrapolarMeasurement.Diff measurement = TetrapolarMeasurement.builder().ohms(rBefore1).thenOhms(rAfter1).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent = resistivity.apparent(measurement.ohms());
        double derivativeApparentByPhi = Math.abs(resistivity.apparent((measurement.ohmsDiff() / measurement.hDiff()) / system.phiFactor()));
        return log(apparent) - log(derivativeApparentByPhi);
      };
      DoubleUnaryOperator d2 = emm -> {
        ElectrodeSystem.Tetrapolar system = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm * 5.0 + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity = Resistivity.of(system);
        TetrapolarMeasurement.Diff measurement = TetrapolarMeasurement.builder().ohms(rBefore2).thenOhms(rAfter2).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent = resistivity.apparent(measurement.ohms());
        double derivativeApparentByPhi = Math.abs(resistivity.apparent((measurement.ohmsDiff() / measurement.hDiff()) / system.phiFactor()));
        return log(apparent) - log(derivativeApparentByPhi);
      };

      double expected1 = Math.abs(d1.applyAsDouble(0.0) - Math.max(d1.applyAsDouble(0.1), d1.applyAsDouble(-0.1)));
      double expected2 = Math.abs(d2.applyAsDouble(0.0) - Math.max(d2.applyAsDouble(0.1), d2.applyAsDouble(-0.1)));

      ParametricFunctional parametricFunctional1 = ParametricFunctional.builder(Metrics.Length.MILLI)
          .system(s -> s.tetrapolar(smm, smm * 3.0).absError(0.1))
          .measurements(m -> m.ohms(rBefore1).thenOhms(rAfter1).hDiff(hDiff, Metrics.Length.MILLI))
          .build();
      ParametricFunctional parametricFunctional2 = ParametricFunctional.builder(Metrics.Length.MILLI)
          .system(s -> s.tetrapolar(5.0 * smm, smm * 3.0).absError(0.1))
          .measurements(m -> m.ohms(rBefore2).thenOhms(rAfter2).hDiff(hDiff, Metrics.Length.MILLI))
          .build();

      FitnessProvider.FitnessProviderRecord fitnessProvider = new FitnessProvider.FitnessProviderRecord(List.of(parametricFunctional1, parametricFunctional2));
      double expected = DoubleStream.of(expected1, expected2).reduce(StrictMath::hypot).orElseThrow();
      assertThat(fitnessProvider.dataErrorNormBase()).isCloseTo(expected, byLessThan(0.001));
    }
  }

  @Nested
  class MaxDiffRelativeTest {

    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        30.971, 31.278, 61.860, 62.479, 10.0, -0.05
        """)
    void dataErrorNorm(double rBefore1, double rAfter1, double rBefore2, double rAfter2, double smm, double hDiff) {
      DoubleUnaryOperator d1 = emm -> {
        ElectrodeSystem.Tetrapolar system = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity = Resistivity.of(system);
        TetrapolarMeasurement.Diff measurement = TetrapolarMeasurement.builder().ohms(rBefore1).thenOhms(rAfter1).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent = resistivity.apparent(measurement.ohms());
        double derivativeApparentByPhi = Math.abs(resistivity.apparent((measurement.ohmsDiff() / measurement.hDiff()) / system.phiFactor()));
        return log(apparent) - log(derivativeApparentByPhi);
      };
      DoubleUnaryOperator d2 = emm -> {
        ElectrodeSystem.Tetrapolar system = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm * 5.0 + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity = Resistivity.of(system);
        TetrapolarMeasurement.Diff measurement = TetrapolarMeasurement.builder().ohms(rBefore2).thenOhms(rAfter2).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent = resistivity.apparent(measurement.ohms());
        double derivativeApparentByPhi = Math.abs(resistivity.apparent((measurement.ohmsDiff() / measurement.hDiff()) / system.phiFactor()));
        return log(apparent) - log(derivativeApparentByPhi);
      };
      DoubleUnaryOperator dShared = emm -> {
        ElectrodeSystem.Tetrapolar system1 = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity1 = Resistivity.of(system1);
        TetrapolarMeasurement.Diff measurement1 = TetrapolarMeasurement.builder().ohms(rBefore1).thenOhms(rAfter1).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent1 = resistivity1.apparent(measurement1.ohms());

        ElectrodeSystem.Tetrapolar system2 = ElectrodeSystem.builder(Metrics.Length.MILLI).tetrapolar(smm * 5.0 + emm, smm * 3.0 - emm).build();
        Resistivity.Step1 resistivity2 = Resistivity.of(system2);
        TetrapolarMeasurement.Diff measurement2 = TetrapolarMeasurement.builder().ohms(rBefore2).thenOhms(rAfter2).hDiff(hDiff, Metrics.Length.MILLI).build();
        double apparent2 = resistivity2.apparent(measurement2.ohms());
        return log(apparent1) - log(apparent2);
      };

      double expected1 = Math.abs(d1.applyAsDouble(0.0) - Math.max(d1.applyAsDouble(0.1), d1.applyAsDouble(-0.1)));
      double expected2 = Math.abs(d2.applyAsDouble(0.0) - Math.max(d2.applyAsDouble(0.1), d2.applyAsDouble(-0.1)));
      double expectedShared = Math.abs(dShared.applyAsDouble(0.0) - Math.max(dShared.applyAsDouble(0.1), dShared.applyAsDouble(-0.1)));

      ParametricFunctional parametricFunctional1 = ParametricFunctional.builder(Metrics.Length.MILLI)
          .system(s -> s.tetrapolar(smm, smm * 3.0).absError(0.1))
          .measurements(m -> m.ohms(rBefore1).thenOhms(rAfter1).hDiffMax(hDiff, Metrics.Length.MILLI))
          .build();
      ParametricFunctional parametricFunctional2 = ParametricFunctional.builder(Metrics.Length.MILLI)
          .system(s -> s.tetrapolar(5.0 * smm, smm * 3.0).absError(0.1))
          .measurements(m -> m.ohms(rBefore2).thenOhms(rAfter2).hDiffMax(hDiff, Metrics.Length.MILLI))
          .build();

      FitnessProvider.FitnessProviderRecord fitnessProvider = new FitnessProvider.FitnessProviderRecord(List.of(parametricFunctional1, parametricFunctional2));
      double expected = DoubleStream.of(expected1, expected2, expectedShared).reduce(StrictMath::hypot).orElseThrow();
      assertThat(fitnessProvider.dataErrorNormBase()).isCloseTo(expected, byLessThan(0.001));
    }
  }
}