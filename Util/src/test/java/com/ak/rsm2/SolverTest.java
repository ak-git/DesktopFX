package com.ak.rsm2;

import com.ak.math.ValuePair;
import com.ak.util.Metrics;
import com.ak.util.Numbers;
import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

class SolverTest {
  private static final Logger LOGGER = LoggerFactory.getLogger(SolverTest.class);

  @Nested
  class WaterTest {
    @Disabled("""
        data Error Norm Base=0,0238 data Error Norm Shift=0,0006 target misfit=0,0244
        alpha = 0,0108; Fitness{0,0475; misfit = 0,0245}; Layer2{k₁₂ = 0,945; h = 4,515 mm}
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        30.971, 61.860, 31.278, 62.479, -0.05
        16.761, 32.246, 16.821, 32.383, -0.05
        13.338, 23.903, 13.357, 23.953, -0.05
        12.187, 20.567, 12.194, 20.589, -0.05
        11.710, 18.986, 11.714, 18.998, -0.05
        11.482, 18.152, 11.484, 18.158, -0.05
        11.361, 17.674, 11.362, 17.678, -0.05
        """)
    void water(double r1, double r2, double r1After, double r2After, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.Diff>of(10.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1After).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2After).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2Relative(K.PLUS_ONE, hMax);
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }

    @Disabled("""
        data Error Norm Base=0,0407 data Error Norm Shift=0,0007 target misfit=0,0414- alpha = 0,0350
        alpha = 0,0330; Fitness{0,0819; misfit = 0,0411}; {Layer2{k₁₂ = 0,951; h = 4,218 mm}; Δh = -0,046 mm}
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        30.971, 61.860, 31.278, 62.479, -0.05
        16.761, 32.246, 16.821, 32.383, -0.05
        13.338, 23.903, 13.357, 23.953, -0.05
        12.187, 20.567, 12.194, 20.589, -0.05
        11.710, 18.986, 11.714, 18.998, -0.05
        11.482, 18.152, 11.484, 18.158, -0.05
        11.361, 17.674, 11.362, 17.678, -0.05
        """)
    void waterMax(double r1, double r2, double r1After, double r2After, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.MaxDiff>of(10.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1After).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2After).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2RelativeDh(new Model.Layer2Relative(K.PLUS_ONE, hMax), Metrics.Length.MILLI.toSI(hDiffMilli));
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }
  }

  @Nested
  class DiffTest {
    @Disabled("""
        e8422_2023_05_25_14_04_43
        -data Error Norm Base=0,0339 alpha = 0 data Error Norm Shift=0,0000 total data Error Norm=0,0339-
        -alpha=0,0050- k₁₂ = -0,211; h = 8,353 mm
        -alpha=0,0065- k₁₂ = -0,284; h = 8,546 mm
        -alpha=0,0070- k₁₂ = -0,238; h = 7,123 mm
        -alpha=0,0070- k₁₂ = -0,231; h = 7,064 mm
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        135.1687, 203.1126, 0.2822034, 0.5831683, 0.150
        137.0167, 207.4542, 0.3620525, 0.7709094, 0.150
        139.6433, 212.6400, 0.4942724, 0.9339182, 0.150
        140.7461, 215.4297, 0.4942724, 0.9339182, 0.150
        """)
    void hDiff(double r1, double r2, double r1Diff, double r2Diff, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.Diff>of(7.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2Relative(K.MINUS_ONE, hMax);
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }

    @Disabled("""
        e8422_2023_05_25_14_04_43
        max dh
        alpha = 0,1277; Fitness{0,2127; misfit = 0,1054}; {Layer2{k₁₂ = -0,173; h = 7,322 mm}; Δh = 0,137 mm}
        alpha = 0,1650; Fitness{0,2313; misfit = 0,1241}; {Layer2{k₁₂ = -0,216; h = 7,337 mm}; Δh = 0,140 mm}
        alpha = 0,1977; Fitness{0,1884; misfit = 0,1305}; {Layer2{k₁₂ = -0,169; h = 5,863 mm}; Δh = 0,147 mm}
        alpha = 0,2025; Fitness{0,1890; misfit = 0,1345}; {Layer2{k₁₂ = -0,162; h = 5,768 mm}; Δh = 0,147 mm}
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        135.1687, 203.1126, 0.2822034, 0.5831683, 0.150
        137.0167, 207.4542, 0.3620525, 0.7709094, 0.150
        139.6433, 212.6400, 0.4942724, 0.9339182, 0.150
        140.7461, 215.4297, 0.4942724, 0.9339182, 0.150
        """)
    void hDiffMax(double r1, double r2, double r1Diff, double r2Diff, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.MaxDiff>of(7.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2RelativeDh(new Model.Layer2Relative(K.MINUS_ONE, hMax), Metrics.Length.MILLI.toSI(hDiffMilli));
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }
  }

  @Nested
  class TwoMaxDiffTest {
    @Disabled("""
        2025-04-16 E-9696 ak 7 мм
        при каждом следующем расчете максимальная h ограничивалась предыдущим результатом
        
        alpha = 0,0716; Fitness{0,1524; misfit = 0,0340}; Layer2{k₁₂ = -0,387; h = 8,889 mm}
        alpha = 0,1074; Fitness{0,1813; misfit = 0,0550}; Layer2{k₁₂ = -0,329; h = 8,343 mm}
        alpha = 0,2653; Fitness{0,3022; misfit = 0,1519}; Layer2{k₁₂ = -0,263; h = 7,840 mm}
        alpha = 0,3542; Fitness{0,3546; misfit = 0,2168}; Layer2{k₁₂ = -0,220; h = 7,316 mm}
        alpha = 0,3401; Fitness{0,3440; misfit = 0,2300}; Layer2{k₁₂ = -0,172; h = 6,808 mm}
        alpha = 0,3764; Fitness{0,3635; misfit = 0,2735}; Layer2{k₁₂ = -0,135; h = 6,269 mm}
        alpha = 0,4225; Fitness{0,3890; misfit = 0,3217}; Layer2{k₁₂ = -0,104; h = 5,770 mm}
        alpha = 0,5867; Fitness{0,4356; misfit = 0,3895}; Layer2{k₁₂ = -0,088; h = 5,240 mm}
        alpha = 1,4140; Fitness{0,6709; misfit = 0,6375}; Layer2{k₁₂ = -0,060; h = 4,697 mm}
        
        112.383, 163.174, 0.2186, 0.4617, 0.09
        111.860, 162.224, 0.2166, 0.4486, 0.09
        111.354, 161.497, 0.1881, 0.426, 0.09
        110.841, 160.642, 0.1767, 0.4176, 0.09
        110.315, 159.82, 0.1616, 0.3707, 0.09
        110.03, 159.285, 0.1463, 0.3389, 0.09
        109.649, 158.674, 0.1281, 0.303, 0.09
        109.834, 158.317, 0.123, 0.3039, 0.09
        109.034, 156.981, 0.083, 0.2771, 0.09
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        112.383, 163.174, 0.2186, 0.4617, 0.09
        """)
    void hDiffLayer2(double r1, double r2, double r1Diff, double r2Diff, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.Diff>of(7.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiff(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2Relative(K.MINUS_ONE, hMax);
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }

    @Disabled("""
        2025-04-16 E-9696 ak 7 мм
        при каждом следующем расчете максимальная h ограничивалась предыдущим результатом
        
        alpha = 00,1815; Fitness{0,2319; misfit = 0,1027}; {Layer2{k₁₂ = -0,313; h = 7,861 mm}; Δh = 0,084 mm}
        alpha = 00,2583; Fitness{0,2586; misfit = 0,1473}; {Layer2{k₁₂ = -0,234; h = 6,931 mm}; Δh = 0,085 mm}
        alpha = 00,4570; Fitness{0,3528; misfit = 0,2733}; {Layer2{k₁₂ = -0,160; h = 5,986 mm}; Δh = 0,087 mm}
        alpha = 00,6835; Fitness{0,4023; misfit = 0,3550}; {Layer2{k₁₂ = -0,122; h = 5,213 mm}; Δh = 0,089 mm}
        alpha = 02,4178; Fitness{0,4308; misfit = 0,3842}; {Layer2{k₁₂ = -0,089; h = 4,423 mm}; Δh = 0,090 mm}
        alpha = 55,0226; Fitness{0,9760; misfit = 0,4401}; {Layer2{k₁₂ = -0,088; h = 4,263 mm}; Δh = 0,090 mm}
        alpha = 54,1566; Fitness{1,0087; misfit = 0,4645}; {Layer2{k₁₂ = -0,080; h = 4,263 mm}; Δh = 0,090 mm}
        alpha = 51,2919; Fitness{1,0073; misfit = 0,4932}; {Layer2{k₁₂ = -0,078; h = 4,263 mm}; Δh = 0,089 mm}
        alpha = 26,4980; Fitness{0,9802; misfit = 0,6820}; {Layer2{k₁₂ = -0,060; h = 4,263 mm}; Δh = 0,089 mm}
        
        112.383, 163.174, 0.2186, 0.4617, 0.09
        111.860, 162.224, 0.2166, 0.4486, 0.09
        111.354, 161.497, 0.1881, 0.426, 0.09
        110.841, 160.642, 0.1767, 0.4176, 0.09
        110.315, 159.82, 0.1616, 0.3707, 0.09
        110.03, 159.285, 0.1463, 0.3389, 0.09
        109.649, 158.674, 0.1281, 0.303, 0.09
        109.834, 158.317, 0.123, 0.3039, 0.09
        109.034, 156.981, 0.083, 0.2771, 0.09
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        112.383, 163.174, 0.2186, 0.4617, 0.09
        111.860, 162.224, 0.2166, 0.4486, 0.09
        111.354, 161.497, 0.1881, 0.426, 0.09
        110.841, 160.642, 0.1767, 0.4176, 0.09
        110.315, 159.82, 0.1616, 0.3707, 0.09
        110.03, 159.285, 0.1463, 0.3389, 0.09
        109.649, 158.674, 0.1281, 0.303, 0.09
        109.834, 158.317, 0.123, 0.3039, 0.09
        109.034, 156.981, 0.083, 0.2771, 0.09
        """)
    void hDiffMaxLayer2(double r1, double r2, double r1Diff, double r2Diff, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.MaxDiff>of(7.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiffMax(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2RelativeDh(new Model.Layer2Relative(K.MINUS_ONE, hMax), Metrics.Length.MILLI.toSI(hDiffMilli));
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }

    @Disabled("""
        2025-04-23 E-9712 ak 6 мм
        Оценка толщины жира по двухслойной модели
        alpha = 0,0037; fitness = 0,1960; {Layer2{k₁₂ = -1,000; h = 14,413 mm}; Δh = 0,166 mm}
        alpha = 0,0577; fitness = 0,0586; {Layer2{k₁₂ = -0,794; h = 3,573 mm}; Δh = 0,005 mm}
        """)
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
        129.040 | 200.188 | 0.155 | 0.660 | 0.180
        124.634 | 183.863 | 0.227 | 0.319 | 0.180
        """)
    void hDiffFat(double r1, double r2, double r1Diff, double r2Diff, double hDiffMilli) {
      Solver.Solution solution = Solver.<TetrapolarMeasurement.ZeroDiff>of(6.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiffZero(hDiffMilli, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiffZero(hDiffMilli, Metrics.Length.MILLI))
          .origin(systems -> {
            double hMax = systems.mapToDouble(inexact -> inexact.hMax(K.PLUS_ONE)).min().orElseThrow();
            return new Model.Layer2RelativeDh(new Model.Layer2Relative(K.MINUS_ONE, hMax), Metrics.Length.MILLI.toSI(hDiffMilli));
          })
          .build().solve();
      LOGGER.atWarn().log(solution::toString);
      Assertions.assertThat(solution).isNotNull();
    }

    @Disabled("""
        2025-04-23 E-9712 ak 6 мм
        129.008, 199.456, 0.0948, 0.2517, 0.09
        128.847, 198.872, 0.0837, 0.2436, 0.09
        128.652, 198.051, 0.0786, 0.2518, 0.09
        
        2025-04-16 E-9696 ak 7 мм
        112.383, 163.174, 0.2186, 0.4617, 0.09
        alpha = 1,0000; fitness = 0,1160; ρ₁ = 1,915 Ω·m; ρ₂ = 10,335 Ω·m; ρ₃ = 4,747 Ω·m; h₁ = 1,760 mm; h₂ = 4,300 mm; Δh₁ = 0,010 mm; Δh₂ = 0,090 mm
        
        111.860, 162.224, 0.2166, 0.4486, 0.09
        111.354, 161.497, 0.1881, 0.426, 0.09
        110.841, 160.642, 0.1767, 0.4176, 0.076
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        112.383, 163.174, 0.2186, 0.4617, 0.09
        """)
    void relative3(double r1, double r2, double r1Diff, double r2Diff, double hDiff) {
      var solution = Solver.<TetrapolarMeasurement.MaxDiff>of(7.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + r1Diff).hDiffMax(hDiff, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + r2Diff).hDiffMax(hDiff, Metrics.Length.MILLI))
          .origin(inexact -> {
                List<ElectrodeSystem.Inexact> systems = inexact.toList();
                double apparent1 = Resistivity.of(systems.getFirst()).apparent(r1);
                double apparent2 = Resistivity.of(systems.getLast()).apparent(r2);
                LOGGER.atDebug().log(() -> DoubleStream.of(apparent1, apparent2)
                    .mapToObj(x -> ValuePair.Name.RHO.of(x, 0.0).toString()).collect(Collectors.joining("; "))
                );
            double hStep = Metrics.Length.MILLI.toSI(0.01);
            int p1 = BigDecimal.valueOf(Metrics.Length.MILLI.toSI(hDiff / 2.0) / hStep).setScale(0, RoundingMode.HALF_DOWN).intValue();
            return new Model.Layer3RelativeDh(
                new Model.Layer3Relative(K.PLUS_ONE, K.MINUS_ONE, hStep, new Model.P(Metrics.Length.MILLI.toSI(2.5) / hStep, Metrics.Length.MILLI.toSI(4.0) / hStep)),
                new Model.P(p1, Metrics.Length.MILLI.toSI(hDiff) / hStep - p1)
                );
              }
          )
          .build().solve(10.0, 1.0, 0.1);
      Assertions.assertThat(solution).hasSize(3).doesNotContainNull().doesNotHaveDuplicates();
    }
  }

  @Nested
  class FourDiffTest {
    @Disabled("""
        2022-05-13 E-7672 ak 6 мм
        148.390, 222.283, 213.328, 243.550,  0.108, 0.582, 0.358, 1.014, 0.210
        146.571, 216.301, 208.746, 236.736, -0.043, 0.139, 0.046, 0.074, 0.210
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        148.390, 222.283, 213.328, 243.550,  0.108, 0.582, 0.358, 1.014, 0.210
        148.390, 222.283, 213.328, 243.550,  0.108, 0.582, 0.358, 1.014, 0.210
        """)
    void relative3(double r1, double r2, double r3, double r4,
                   double dr1, double dr2, double dr3, double dr4, double hDiff) {
      Collection<Solver.Solution> solution = Solver.<TetrapolarMeasurement.Diff>of(6.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + dr1).hDiff(hDiff, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + dr2).hDiff(hDiff, Metrics.Length.MILLI))
          .system2x4(m -> m.ohms(r3).thenOhms(r3 + dr3).hDiff(hDiff, Metrics.Length.MILLI))
          .system6x4(m -> m.ohms(r4).thenOhms(r4 + dr4).hDiff(hDiff, Metrics.Length.MILLI))
          .origin(inexact -> {
                List<ElectrodeSystem.Inexact> systems = inexact.toList();
                double[] rs = {r1, r2, r3, r4};
                double rhoMin = Double.MAX_VALUE;
                double rhoMax = Double.MIN_VALUE;
                for (int i = 0; i < rs.length; i++) {
                  double apparent = Resistivity.of(systems.get(i)).apparent(rs[i]);
                  LOGGER.atDebug().addKeyValue("rho", apparent).log(systems.get(i).toString());
                  rhoMin = Math.min(rhoMin, apparent);
                  rhoMax = Math.max(rhoMax, apparent);
                }

            double hStep = Metrics.Length.MILLI.toSI(0.005);
                int dp2 = Numbers.toInt(Metrics.Length.MILLI.toSI(hDiff) / hStep);
                return new Model.Layer3RelativeDh(new Model.Layer3Relative(K.PLUS_ONE, K.MINUS_ONE,
                    hStep, new Model.P(
                    Metrics.Length.MILLI.toSI(2.0) / hStep,
                    Metrics.Length.MILLI.toSI(3.0) / hStep
                )
                ), new Model.P(0, dp2));
              }
          )
          .build().solve(100.0, 1.0, 0.01);
      Assertions.assertThat(solution).hasSize(3).doesNotContainNull().doesNotHaveDuplicates();
    }

    @Disabled("""
        2022-05-13 E-7672 ak 6 мм
        148.390, 222.283, 213.328, 243.550,  0.108, 0.582, 0.358, 1.014, 0.210
        146.571, 216.301, 208.746, 236.736, -0.043, 0.139, 0.046, 0.074, 0.210
        """)
    @ParameterizedTest
    @CsvSource(delimiter = ',', textBlock = """
        148.390, 222.283, 213.328, 243.550,  0.108, 0.582, 0.358, 1.014, 0.210
        146.571, 216.301, 208.746, 236.736, -0.043, 0.139, 0.046, 0.074, 0.210
        """)
    void absolute3(double r1, double r2, double r3, double r4,
                   double dr1, double dr2, double dr3, double dr4, double hDiff) {
      Collection<Solver.Solution> solution = Solver.<TetrapolarMeasurement.Diff>of(6.0, Metrics.Length.MILLI)
          .system1x3(m -> m.ohms(r1).thenOhms(r1 + dr1).hDiff(hDiff, Metrics.Length.MILLI))
          .system5x3(m -> m.ohms(r2).thenOhms(r2 + dr2).hDiff(hDiff, Metrics.Length.MILLI))
          .system2x4(m -> m.ohms(r3).thenOhms(r3 + dr3).hDiff(hDiff, Metrics.Length.MILLI))
          .system6x4(m -> m.ohms(r4).thenOhms(r4 + dr4).hDiff(hDiff, Metrics.Length.MILLI))
          .origin(inexact -> {
            List<ElectrodeSystem.Inexact> systems = inexact.toList();
            double[] rs = {r1, r2, r3, r4};
            double rhoMin = Double.MAX_VALUE;
            double rhoMax = Double.MIN_VALUE;
            for (int i = 0; i < rs.length; i++) {
              double apparent = Resistivity.of(systems.get(i)).apparent(rs[i]);
              LOGGER.atDebug().addKeyValue("rho", apparent).log(systems.get(i).toString());
              rhoMin = Math.min(rhoMin, apparent);
              rhoMax = Math.max(rhoMax, apparent);
            }

            double hStep = Metrics.Length.MILLI.toSI(0.01);
            int dp1 = Numbers.toInt(Metrics.Length.MILLI.toSI(0.0) / hStep);
            int dp2 = Numbers.toInt(Metrics.Length.MILLI.toSI(hDiff) / hStep) - dp1;
            return new Model.Layer3AbsoluteDh(new Model.Layer3Absolute(rhoMin, rhoMax, rhoMin,
                hStep, new Model.P(
                Metrics.Length.MILLI.toSI(2.0) / hStep,
                Metrics.Length.MILLI.toSI(3.0) / hStep
            )
            ), new Model.P(dp1, dp2));
              }
          )
          .build().solve(1.0, 0.1, 0.01);
      Assertions.assertThat(solution).hasSize(3).doesNotContainNull().doesNotHaveDuplicates();
    }
  }
}
