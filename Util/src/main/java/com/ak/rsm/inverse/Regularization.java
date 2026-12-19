package com.ak.rsm.inverse;

import com.ak.math.ModelVariable;
import com.ak.math.Simplex;
import com.ak.rsm.system.InexactTetrapolarSystem;
import com.ak.util.Numbers;
import com.ak.util.Strings;

import java.util.Collection;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Function;
import java.util.function.ToDoubleBiFunction;
import java.util.stream.DoubleStream;

import static java.lang.StrictMath.log;

public interface Regularization {
  enum Interval {
    ZERO_MAX {
      @Override
      Regularization innerOf(double alpha, Collection<InexactTetrapolarSystem> inexactSystems) {
        return new AbstractRegularization(inexactSystems) {
          @Override
          public double of(double... kw) {
            double k = kw[0];
            double hToL = kw[1];

            Simplex.Bounds hInterval = hInterval(k);
            if (hInterval.isIn(hToL)) {
              return alpha * Numbers.regularization(hToL, hInterval.min(), hInterval.max());
            }
            else {
              return Double.POSITIVE_INFINITY;
            }
          }
        };
      }
    },
    ZERO_MAX_LOG {
      @Override
      Regularization innerOf(double alpha, Collection<InexactTetrapolarSystem> inexactSystems) {
        return new AbstractRegularization(inexactSystems) {
          @Override
          public double of(double... kw) {
            double k = kw[0];
            double hToL = kw[1];

            Simplex.Bounds hInterval = hInterval(k);
            if (hInterval.isIn(hToL)) {
              return alpha * Numbers.regularization(log(hToL), log(hInterval.min()), log(hInterval.max()));
            }
            else {
              return Double.POSITIVE_INFINITY;
            }
          }
        };
      }
    },
    MAX_K {
      @Override
      Regularization innerOf(double alpha, Collection<InexactTetrapolarSystem> inexactSystems) {
        return new AbstractRegularization(inexactSystems) {
          @Override
          public double of(double... kw) {
            double k = Math.abs(kw[0]);
            return alpha * Numbers.regularization(k, 0.0, 2.0);
          }
        };
      }
    };

    public final Function<Collection<InexactTetrapolarSystem>, Regularization> of(double alpha) {
      return new Function<>() {
        @Override
        public Regularization apply(Collection<InexactTetrapolarSystem> inexactSystems) {
          return innerOf(alpha, inexactSystems);
        }

        @Override
        public String toString() {
          return "RegularizationFunction{%s, %s = %s}".formatted(name(), Strings.ALPHA,
              ModelVariable.format(alpha, ModelVariable.afterZero(alpha / 10.0)));
        }
      };
    }

    abstract Regularization innerOf(double alpha, Collection<InexactTetrapolarSystem> inexactSystems);
  }

  abstract class AbstractRegularization implements Regularization {
    private final Collection<InexactTetrapolarSystem> inexactSystems;
    private final DoubleUnaryOperator max;
    private final DoubleUnaryOperator min;

    private AbstractRegularization(Collection<InexactTetrapolarSystem> inexactSystems) {
      this.inexactSystems = Set.copyOf(inexactSystems);
      max = newMergeHorizons(InexactTetrapolarSystem::getHMax, DoubleStream::min);
      min = newMergeHorizons(InexactTetrapolarSystem::getHMin, DoubleStream::max);
    }

    @Override
    public final Simplex.Bounds hInterval(double k) {
      return new Simplex.Bounds(min.applyAsDouble(k), max.applyAsDouble(k));
    }

    private DoubleUnaryOperator newMergeHorizons(ToDoubleBiFunction<InexactTetrapolarSystem, Double> toHorizon,
                                                 Function<DoubleStream, OptionalDouble> selector) {
      double baseL = InexactTetrapolarSystem.getBaseL(inexactSystems);
      return k -> selector
          .apply(inexactSystems.stream().mapToDouble(system -> toHorizon.applyAsDouble(system, k)))
          .orElseThrow() / baseL;
    }
  }

  double of(double... kw);

  Simplex.Bounds hInterval(double k);
}
