package com.ak.rsm2;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

sealed interface FitnessProvider extends BiFunction<FitnessProvider.Alpha, Model, FitnessProvider.Inequality>, ModelConverter {
  double dataErrorNormBase();

  @Override
  Model toAbsolute(Model model);

  default Collection<Model> cache() {
    return List.of();
  }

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

  final class CachedFitnessProvider implements FitnessProvider {
    private record FitnessProviderRecord(List<ParametricFunctional> parametricFunctionals,
                                         double dataErrorNormBase) implements FitnessProvider {
      private FitnessProviderRecord(List<ParametricFunctional> parametricFunctionals, double dataErrorNormBase) {
        if (dataErrorNormBase < 0) {
          throw new IllegalArgumentException("%f".formatted(dataErrorNormBase));
        }
        this.parametricFunctionals = List.copyOf(Objects.requireNonNull(parametricFunctionals));
        this.dataErrorNormBase = dataErrorNormBase;
      }

      private FitnessProviderRecord(List<ParametricFunctional> parametricFunctionals) {
        this(parametricFunctionals,
            DoubleStream.concat(
                parametricFunctionals.stream().mapToDouble(ParametricFunctional::dataErrorNorm),
                DoubleStream.of(parametricFunctionals.stream().mapToDouble(ParametricFunctional::dataErrorNormShared).sum())
            ).reduce(Math::hypot).orElseThrow()
        );
      }

      @Override
      public Inequality apply(Alpha alpha, Model model) {
        double stab = 0.0;
        double misfit = 0.0;
        for (int i = 0; i < parametricFunctionals.size(); i++) {
          ParametricFunctional f = parametricFunctionals.get(i);
          stab += f.regularization(ParametricFunctional.Regularization.ZERO_MAX_LOG).applyAsDouble(model);
          if (Double.isFinite(stab)) {
            misfit = StrictMath.hypot(misfit, f.misfit().applyAsDouble(model));
            if (Double.isFinite(misfit)) {
              if (i > 0) {
                double v2 = parametricFunctionals.get(i).misfitShared().applyAsDouble(model);
                double v1 = parametricFunctionals.get(i - 1).misfitShared().applyAsDouble(model);
                misfit = StrictMath.hypot(misfit, v2 - v1);
              }
            }
            else {
              return Inequality.MAX;
            }
          }
          else {
            return Inequality.MAX;
          }
        }
        return new Inequality(stab, misfit);
      }

      @Override
      public Model toAbsolute(Model model) {
        return parametricFunctionals.stream().map(parametricFunctional -> parametricFunctional.toAbsolute(model))
            .reduce(Mergeable::merge).orElseThrow();
      }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(CachedFitnessProvider.class);
    private final Cache<Model, Inequality> inequalityCache;
    private final FitnessProvider provider;

    public CachedFitnessProvider(List<ParametricFunctional> parametricFunctionals) {
      var caffeine = Caffeine.newBuilder().maximumSize(1 << 20);
      if (LOGGER.isDebugEnabled()) {
        caffeine.recordStats();
      }
      inequalityCache = caffeine.build();
      provider = new FitnessProviderRecord(parametricFunctionals);
    }

    @Override
    public double dataErrorNormBase() {
      return provider.dataErrorNormBase();
    }

    @Override
    public Inequality apply(Alpha alpha, Model model) {
      Inequality cached = inequalityCache.get(model, m -> provider.apply(alpha, m));
      if (Inequality.MAX.equals(cached)) {
        inequalityCache.invalidate(model);
        return Inequality.MAX;
      }
      else {
        double fitness = StrictMath.hypot(cached.misfit, StrictMath.sqrt(alpha.value * cached.fitness));
        return new Inequality(fitness, cached.misfit);
      }
    }

    @Override
    public Model toAbsolute(Model model) {
      CacheStats stats = inequalityCache.stats();
      if (stats.hitCount() > 0) {
        LOGGER.atDebug()
            .addKeyValue("hitRate", () -> {
              int hitRate = Math.toIntExact(stats.hitCount() * 100 / (stats.hitCount() + stats.missCount()));
              return "%d %%".formatted(hitRate);
            })
            .log(stats::toString);
      }
      return provider.toAbsolute(model);
    }

    @Override
    public Collection<Model> cache() {
      return inequalityCache.asMap().keySet().stream()
          .collect(
              Collectors.collectingAndThen(
                  Collectors.toList(),
                  l -> {
                    Collections.shuffle(l);
                    return l;
                  }
              )
          );
    }
  }
}
