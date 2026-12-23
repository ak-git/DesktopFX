package com.ak.rsm2;

import com.ak.util.Metrics;
import com.ak.util.Strings;
import org.jspecify.annotations.Nullable;

import java.util.StringJoiner;

import static com.ak.util.Strings.PLUS_MINUS;
import static com.ak.util.Strings.SPACE;
import static javax.measure.MetricPrefix.MILLI;
import static tech.units.indriya.unit.Units.METRE;

public sealed interface ModelParam<T extends ModelParam<T>> extends Mergeable<T> {
  double value();

  double absError();

  abstract sealed class AbstractModelParam<T extends ModelParam<T>> implements ModelParam<T> {
    private final double value;
    private final double absError;

    AbstractModelParam(double value, double absError) {
      this.value = value;
      this.absError = Math.abs(absError);
    }

    @Override
    public final double value() {
      return value;
    }

    @Override
    public final double absError() {
      return absError;
    }

    @Override
    public T merge(T that) {
      var sigma1Q = StrictMath.pow(absError(), 2.0);
      var sigma2Q = StrictMath.pow(that.absError(), 2.0);
      double k = 0.5;
      if (sigma1Q > 0 || sigma2Q > 0) {
        k = sigma2Q / (sigma1Q + sigma2Q);
      }
      double avg = k * value() + (1.0 - k) * that.value();
      double sigmaAvg = 1.0 / Math.sqrt((1.0 / sigma1Q + 1.0 / sigma2Q));
      return of(avg, sigmaAvg);
    }

    @Override
    public String toString() {
      double v = fromSI(value);
      double e = fromSI(absError);
      if (absError > 0) {
        int afterZero = afterZero(e);
        return toString(
            new StringJoiner(SPACE)
                .add(format(v, afterZero)).add(PLUS_MINUS).add(format(e, afterZero + 1)).toString()
        );
      }
      else {
        return toString(Double.isFinite(v) ? "%6.3f".formatted(v).strip() : Double.toString(v));
      }
    }

    @Override
    public final boolean equals(@Nullable Object o) {
      if (this == o) {
        return true;
      }
      if (o == null || !getClass().equals(o.getClass())) {
        return false;
      }
      return toString().equals(o.toString());
    }

    @Override
    public final int hashCode() {
      return toString().hashCode();
    }

    double fromSI(double si) {
      return si;
    }

    abstract T of(double value, double absError);

    abstract String toString(String base);

    private static String format(double value, int afterZero) {
      return "%%.%df".formatted(afterZero).formatted(value);
    }

    private static int afterZero(double absError) {
      if (absError > 0.0) {
        return (int) Math.abs(Math.min(Math.floor(StrictMath.log10(absError)), 0));
      }
      else {
        return 1;
      }
    }
  }

  final class K extends AbstractModelParam<K> {
    K(double value, double absError) {
      super(value, absError);
    }

    @Override
    K of(double value, double absError) {
      return new K(value, absError);
    }

    @Override
    String toString(String base) {
      return "k = %s".formatted(base);
    }
  }

  final class K12 extends AbstractModelParam<K12> {
    K12(double value, double absError) {
      super(value, absError);
    }

    @Override
    K12 of(double value, double absError) {
      return new K12(value, absError);
    }

    @Override
    String toString(String base) {
      return "k%s%s = %s".formatted(Strings.low(1), Strings.low(2), base);
    }
  }

  final class K23 extends AbstractModelParam<K23> {
    K23(double value, double absError) {
      super(value, absError);
    }

    @Override
    K23 of(double value, double absError) {
      return new K23(value, absError);
    }

    @Override
    String toString(String base) {
      return "k%s%s = %s".formatted(Strings.low(2), Strings.low(3), base);
    }
  }

  abstract sealed class NonNegativeModelParam<T extends ModelParam<T>> extends AbstractModelParam<T> {
    NonNegativeModelParam(double value, double absError) {
      if (value < 0.0) {
        throw new IllegalArgumentException("value %f must be non-negative".formatted(value));
      }
      super(value, absError);
    }
  }

  final class Rho1 extends NonNegativeModelParam<Rho1> {
    public Rho1(double value, double absError) {
      super(value, absError);
    }

    @Override
    Rho1 of(double value, double absError) {
      return new Rho1(value, absError);
    }

    @Override
    String toString(String base) {
      return Strings.rho(1, base);
    }
  }

  final class Rho2 extends NonNegativeModelParam<Rho2> {
    public Rho2(double value, double absError) {
      super(value, absError);
    }

    @Override
    Rho2 of(double value, double absError) {
      return new Rho2(value, absError);
    }

    @Override
    String toString(String base) {
      return Strings.rho(2, base);
    }
  }

  final class Rho3 extends NonNegativeModelParam<Rho3> {
    public Rho3(double value, double absError) {
      super(value, absError);
    }

    @Override
    Rho3 of(double value, double absError) {
      return new Rho3(value, absError);
    }

    @Override
    String toString(String base) {
      return Strings.rho(3, base);
    }
  }

  final class H extends NonNegativeModelParam<H> {
    public H(double value, double absError) {
      super(value, absError);
    }

    @Override
    H of(double value, double absError) {
      return new H(value, absError);
    }

    @Override
    String toString(String base) {
      return "h = %s %s".formatted(base, MILLI(METRE));
    }

    @Override
    double fromSI(double si) {
      return Metrics.Length.METRE.to(si, MILLI(METRE));
    }
  }

  final class H1 extends NonNegativeModelParam<H1> {
    public H1(double value, double absError) {
      super(value, absError);
    }

    @Override
    H1 of(double value, double absError) {
      return new H1(value, absError);
    }

    @Override
    String toString(String base) {
      return Strings.h(1, base);
    }

    @Override
    double fromSI(double si) {
      return Metrics.Length.METRE.to(si, MILLI(METRE));
    }
  }

  final class H2 extends NonNegativeModelParam<H2> {
    public H2(double value, double absError) {
      super(value, absError);
    }

    @Override
    H2 of(double value, double absError) {
      return new H2(value, absError);
    }

    @Override
    String toString(String base) {
      return Strings.h(2, base);
    }

    @Override
    double fromSI(double si) {
      return Metrics.Length.METRE.to(si, MILLI(METRE));
    }
  }

  final class DH1 extends NonNegativeModelParam<DH1> {
    public DH1(double value, double absError) {
      super(value, absError);
    }

    @Override
    DH1 of(double value, double absError) {
      return new DH1(value, absError);
    }

    @Override
    String toString(String base) {
      return "%s%s".formatted(Strings.CAP_DELTA, Strings.h(1, base));
    }

    @Override
    double fromSI(double si) {
      return Metrics.Length.METRE.to(si, MILLI(METRE));
    }
  }

  final class DH2 extends NonNegativeModelParam<DH2> {
    public DH2(double value, double absError) {
      super(value, absError);
    }

    @Override
    DH2 of(double value, double absError) {
      return new DH2(value, absError);
    }

    @Override
    String toString(String base) {
      return "%s%s".formatted(Strings.CAP_DELTA, Strings.h(2, base));
    }

    @Override
    double fromSI(double si) {
      return Metrics.Length.METRE.to(si, MILLI(METRE));
    }
  }
}
