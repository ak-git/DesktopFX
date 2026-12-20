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

  abstract sealed class PositiveModelParam<T extends ModelParam<T>> extends AbstractModelParam<T> {
    PositiveModelParam(double value, double absError) {
      if (value <= 0.0) {
        throw new IllegalArgumentException("value %f must be greater than zero".formatted(value));
      }
      super(value, absError);
    }
  }

  final class Rho1 extends PositiveModelParam<Rho1> {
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

  final class Rho2 extends PositiveModelParam<Rho2> {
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

  final class H extends PositiveModelParam<H> {
    public H(double value, double absError) {
      super(value, absError);
    }

    public H(double value) {
      this(value, 0.0);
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
}
