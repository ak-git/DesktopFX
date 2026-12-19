package com.ak.rsm2;

import com.ak.math.ModelVariable;
import com.ak.util.Metrics;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.SecureRandom;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

class ModelTest {
  private static final RandomGenerator RANDOM = new SecureRandom();

  @Nested
  class Layer2RelativeTest {
    @ParameterizedTest
    @ValueSource(doubles = {-1.1, -1.0, -0.9, 0.0, 0.9, 1.0, 1.1})
    void get(double k) {
      Model.Layer2Model.Relative layer2Relative = new Model.Layer2Model.Relative(K.of(k), Math.clamp(RANDOM.nextDouble() - 0.5, 0.0, 1.0));
      assertAll(layer2Relative.toString(),
          () -> assertThat(layer2Relative.k().value()).isBetween(-1.0, 1.0),
          () -> assertThat(layer2Relative.h()).isNotNegative()
      );
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
         2.0 | 10.0 | 0.0
        10.0 |  5.0 | 1.0
         0.0 |  5.0 | 1.0
        10.0 |  0.0 | 1.0
        """)
    void get(double rho1, double rho2, double h) {
      K k = K.of(rho1, rho2);
      Model.Layer2Model.Relative layer2Relative = new Model.Layer2Model.Relative(k, h);
      assertAll(layer2Relative.toString(),
          () -> assertThat(layer2Relative.k().value()).isBetween(-1.0, 1.0),
          () -> assertThat(layer2Relative.h()).isNotNegative(),
          () -> assertThat(layer2Relative.toString()).contains(
              Stream.of(ModelVariable.Name.K12.of(k.value(), 0.0), ModelVariable.Name.H.of(h, 0.0))
                  .map(ModelVariable::toString).collect(Collectors.joining("; "))
          )
      );
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1.0})
    void negativeH(double h) {
      assertThatIllegalArgumentException().isThrownBy(() -> new Model.Layer2Model.Relative(K.of(RANDOM.nextDouble()), h))
          .withMessageStartingWith("h = ").withMessageEndingWith("must be non-negative");
    }
  }

  @Nested
  class Layer2RelativeDhTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
         2.0 | 10.0 | 0.0 | 0.180
        10.0 |  5.0 | 1.0 | -0.09
         0.0 |  5.0 | 1.0 | 0.180
        10.0 |  0.0 | 1.0 | 0.000
        """)
    void get(double rho1, double rho2, double hmm, double dhmm) {
      K k = K.of(rho1, rho2);
      double h = Metrics.Length.MILLI.toSI(hmm);
      double dh = Metrics.Length.MILLI.toSI(dhmm);
      Model.Layer2DhModel.Relative layer2Relative = new Model.Layer2DhModel.Relative(k, h, dh);
      assertAll(layer2Relative.toString(),
          () -> assertThat(layer2Relative.relative().k().value()).isBetween(-1.0, 1.0),
          () -> assertThat(layer2Relative.relative().h()).isNotNegative(),
          () -> assertThat(layer2Relative.dh()).isEqualTo(dh),
          () -> assertThat(layer2Relative.toString())
              .contains(
                  Stream.of(ModelVariable.Name.K12.of(k.value(), 0.0), ModelVariable.Name.H.of(h, 0.0))
                      .map(ModelVariable::toString).collect(Collectors.joining("; "))
              ).contains(ModelVariable.Name.DH.of(dh, 0.0).toString())
      );
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1.0})
    void negativeH(double h) {
      assertThatIllegalArgumentException().isThrownBy(() -> new Model.Layer2DhModel.Relative(K.of(RANDOM.nextDouble()), h, RANDOM.nextDouble()))
          .withMessageStartingWith("h = ").withMessageEndingWith("must be non-negative");
    }
  }

  @Nested
  class Layer3RelativeTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
         2.0 | 8.0 | 4.0 | 1.0 | 2.0
         2.0 | 1.0 | 4.0 | 2.0 | 1.0
        """)
    void get(double rho1, double rho2, double rho3, double h1mm, double h2mh1mm) {
      K k1 = K.of(rho1, rho2);
      K k2 = K.of(rho2, rho3);
      double hStep = Metrics.Length.MILLI.toSI(0.01);
      double h1 = Metrics.Length.MILLI.toSI(h1mm);
      double h2mh1 = Metrics.Length.MILLI.toSI(h2mh1mm);
      Model.Layer3Model.Relative layer3 = new Model.Layer3Model.Relative(k1, k2, hStep, new Model.P(h1 / hStep, h2mh1 / hStep));
      assertAll(layer3.toString(),
          () -> assertThat(layer3.k1().value()).isBetween(-1.0, 1.0),
          () -> assertThat(layer3.k2().value()).isBetween(-1.0, 1.0),
          () -> assertThat(layer3.hStep()).isNotNegative(),
          () -> assertThat(layer3.p().p1()).isNotNegative(),
          () -> assertThat(layer3.p().p2mp1()).isNotNegative(),
          () -> assertThat(layer3.p().pSum()).isEqualTo(layer3.p().p1() + layer3.p().p2mp1()),
          () -> assertThat(layer3.toString()).contains(
              Stream.of(
                      ModelVariable.Name.K12.of(k1.value(), 0.0),
                      ModelVariable.Name.K23.of(k2.value(), 0.0),
                      ModelVariable.Name.H1.of(h1, 0.0),
                      ModelVariable.Name.H2.of(h1 + h2mh1, 0.0)
                  )
                  .map(ModelVariable::toString).collect(Collectors.joining("; "))
          )
      );
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1.0})
    void negativeH(double h) {
      assertThatIllegalArgumentException().isThrownBy(() -> new Model.Layer3Model.Relative(
              K.of(RANDOM.nextDouble()), K.of(RANDOM.nextDouble()), h, new Model.P(0, 0))
          )
          .withMessageStartingWith("hStep = ").withMessageEndingWith("must be non-negative");
    }
  }

  @Nested
  class Layer3RelativeDhTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
         2.0 | 8.0 | 4.0 | 1.0 | 2.0 | 0.01 | 0.18
         2.0 | 1.0 | 4.0 | 2.0 | 1.0 | 0.02 | 0.09
        """)
    void get(double rho1, double rho2, double rho3, double h1mm, double h2mh1mm, double dh1mm, double dh2mm) {
      K k1 = K.of(rho1, rho2);
      K k2 = K.of(rho2, rho3);
      double hStep = Metrics.Length.MILLI.toSI(0.01);
      double h1 = Metrics.Length.MILLI.toSI(h1mm);
      double h2mh1 = Metrics.Length.MILLI.toSI(h2mh1mm);
      double dh1 = Metrics.Length.MILLI.toSI(dh1mm);
      double dh2mh1 = Metrics.Length.MILLI.toSI(dh2mm);
      Model.Layer3DhModel.Relative layer3 = new Model.Layer3DhModel.Relative(
          new Model.Layer3Model.Relative(k1, k2, hStep, new Model.P(h1 / hStep, h2mh1 / hStep)),
          new Model.P(dh1 / hStep, dh2mh1 / hStep)
      );
      Model.Layer3Model.Relative relative = layer3.relative();
      assertAll(layer3.toString(),
          () -> assertThat(relative.k1().value()).isBetween(-1.0, 1.0),
          () -> assertThat(relative.k1().value()).isBetween(-1.0, 1.0),
          () -> assertThat(relative.hStep()).isNotNegative(),
          () -> assertThat(relative.p().p1()).isNotNegative(),
          () -> assertThat(relative.p().p2mp1()).isNotNegative(),
          () -> assertThat(relative.p().pSum()).isEqualTo(relative.p().p1() + relative.p().p2mp1()),
          () -> assertThat(layer3.dp().p1()).isNotNegative(),
          () -> assertThat(layer3.dp().p2mp1()).isNotNegative(),
          () -> assertThat(layer3.dp().pSum()).isEqualTo(layer3.dp().p1() + layer3.dp().p2mp1()),
          () -> assertThat(layer3.toString()).contains(
              Stream.of(
                      ModelVariable.Name.K12.of(k1.value(), 0.0),
                      ModelVariable.Name.K23.of(k2.value(), 0.0),
                      ModelVariable.Name.H1.of(h1, 0.0),
                      ModelVariable.Name.H2.of(h1 + h2mh1, 0.0)
                  )
                  .map(ModelVariable::toString).collect(Collectors.joining("; "))
          ),
          () -> assertThat(layer3.toString()).contains(
              Stream.of(
                      ModelVariable.Name.DH1.of(dh1, 0.0),
                      ModelVariable.Name.DH2.of(dh1 + dh2mh1, 0.0)
                  )
                  .map(ModelVariable::toString).collect(Collectors.joining("; "))
          )
      );
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1.0})
    void negativeH(double h) {
      assertThatIllegalArgumentException().isThrownBy(() -> new Model.Layer3DhModel.Relative(new Model.Layer3Model.Relative(
              K.of(RANDOM.nextDouble()), K.of(RANDOM.nextDouble()),
              h, new Model.P(0, 0)
          ), new Model.P(0, 0)))
          .withMessageStartingWith("hStep = ").withMessageEndingWith("must be non-negative");
    }
  }
}