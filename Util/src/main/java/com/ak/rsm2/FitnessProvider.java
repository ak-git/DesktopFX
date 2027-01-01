package com.ak.rsm2;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.DoubleStream;

sealed interface FitnessProvider extends BiFunction<FitnessProvider.Alpha, Model, FitnessProvider.Inequality>, ModelConverter {
  double dataErrorNormBase();

  @Override
  Model toAbsolute(Model model);

  record Alpha(double value) {
    public Alpha {
      if (value < 0.0) {
        throw new IllegalArgumentException("fitness %f < 0".formatted(value));
      }
    }

    @Override
    public String toString() {
      return "alpha = %.4f".formatted(value);
    }
  }

  record Inequality(double fitness, double misfit) {
    public static final Inequality MAX = new Inequality(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);
    public static final Inequality MIN = new Inequality(0.0, 0.0);

    public Inequality {
      if (fitness < 0) {
        throw new IllegalArgumentException("fitness %f < 0".formatted(fitness));
      }
      if (misfit < 0) {
        throw new IllegalArgumentException("misfit %f < 0".formatted(misfit));
      }
    }

    @Override
    public String toString() {
      return "Inequality{%.4f; misfit = %.4f}".formatted(fitness, misfit);
    }
  }

  record FitnessProviderRecord(Collection<ParametricFunctional> parametricFunctionals,
                               double dataErrorNormBase) implements FitnessProvider {
    private static final Logger LOGGER = LoggerFactory.getLogger(FitnessProviderRecord.class);
    private static final Cache<Model, Inequality> FITNESS_CACHE = Caffeine.newBuilder().maximumSize(1 << 20).recordStats().build();

    public FitnessProviderRecord(Collection<ParametricFunctional> parametricFunctionals, double dataErrorNormBase) {
      if (dataErrorNormBase < 0) {
        throw new IllegalArgumentException("%f".formatted(dataErrorNormBase));
      }
      this.parametricFunctionals = List.copyOf(parametricFunctionals);
      this.dataErrorNormBase = dataErrorNormBase;
    }

    public FitnessProviderRecord(Collection<ParametricFunctional> parametricFunctionals) {
      this(parametricFunctionals,
          DoubleStream.concat(
              parametricFunctionals.stream().mapToDouble(ParametricFunctional::dataErrorNorm),
              DoubleStream.of(parametricFunctionals.stream().mapToDouble(ParametricFunctional::dataErrorNormShared).sum())
          ).reduce(Math::hypot).orElseThrow()
      );
    }

    @Override
    public Inequality apply(Alpha alpha, Model model) {
      Inequality cached = FITNESS_CACHE.get(model, m -> {
        double stab = parametricFunctionals.stream()
            .mapToDouble(f -> f.regularization(ParametricFunctional.Regularization.ZERO_MAX_LOG).applyAsDouble(m))
            .sum();
        if (Double.isFinite(stab)) {
          double misfit = parametricFunctionals.stream()
              .mapToDouble(f -> f.misfit().applyAsDouble(m)).reduce(StrictMath::hypot).orElseThrow();
          if (Double.isFinite(misfit)) {
            var parametricFunctionals = this.parametricFunctionals.stream().toList();
            for (int i = 1; i < parametricFunctionals.size(); i++) {
              double v2 = parametricFunctionals.get(i).misfitShared().applyAsDouble(m);
              double v1 = parametricFunctionals.get(i - 1).misfitShared().applyAsDouble(m);
              misfit = StrictMath.hypot(misfit, v2 - v1);
            }
            return new Inequality(stab, misfit);
          }
        }
        return Inequality.MAX;
      });
      if (Inequality.MAX.equals(cached)) {
        FITNESS_CACHE.invalidate(model);
        return Inequality.MAX;
      }
      else {
        double fitness = StrictMath.hypot(cached.misfit, StrictMath.sqrt(alpha.value * cached.fitness));
        return new Inequality(fitness, cached.misfit);
      }
    }

    @Override
    public Model toAbsolute(Model model) {
      LOGGER.atDebug().log(FITNESS_CACHE.stats()::toString);
      return parametricFunctionals.stream().map(parametricFunctional -> parametricFunctional.toAbsolute(model))
          .reduce(Mergeable::merge).orElseThrow();
    }
  }
}
