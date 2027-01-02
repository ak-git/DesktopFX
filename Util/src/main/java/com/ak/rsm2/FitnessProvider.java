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
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;

sealed interface FitnessProvider extends Function<Model, FitnessProvider.Residual>, ModelConverter {
  double dataErrorNormBase();

  @Override
  Model toAbsolute(Model model);

  default Collection<Model> cache() {
    return List.of();
  }

  Residual applyCached(Model model);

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

  record Residual(double misfit, double stabilizing) implements Function<Alpha, Inequality> {
    public static final Residual MAX = new Residual(Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);

    public Residual {
      if (misfit < 0) {
        throw new IllegalArgumentException("misfit %f < 0".formatted(misfit));
      }
      if (stabilizing < 0) {
        throw new IllegalArgumentException("stabilizing %f < 0".formatted(stabilizing));
      }
    }

    @Override
    public String toString() {
      return "Residual{misfit = %.4f; stab = %.4f}".formatted(misfit, stabilizing);
    }

    @Override
    public Inequality apply(Alpha alpha) {
      double fitness = StrictMath.hypot(misfit, StrictMath.sqrt(alpha.value * stabilizing));
      return new Inequality(fitness, misfit);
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
      if (fitness < misfit) {
        throw new IllegalArgumentException("fitness %f < misfit %f".formatted(fitness, misfit));
      }
    }

    @Override
    public String toString() {
      return "Inequality{fitness = %.4f; misfit = %.4f}".formatted(fitness, misfit);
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
      public Residual apply(Model model) {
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
              return Residual.MAX;
            }
          }
          else {
            return Residual.MAX;
          }
        }
        return new Residual(misfit, stab);
      }

      @Override
      public Residual applyCached(Model model) {
        return apply(model);
      }

      @Override
      public Model toAbsolute(Model model) {
        return parametricFunctionals.stream().map(parametricFunctional -> parametricFunctional.toAbsolute(model))
            .reduce(Mergeable::merge).orElseThrow();
      }
    }

    private static final Logger LOGGER = LoggerFactory.getLogger(CachedFitnessProvider.class);
    private final Cache<Model, Residual> residualCache;
    private final FitnessProvider provider;

    public CachedFitnessProvider(List<ParametricFunctional> parametricFunctionals) {
      var caffeine = Caffeine.newBuilder().maximumSize(1 << 20);
      if (LOGGER.isDebugEnabled()) {
        caffeine.recordStats();
      }
      residualCache = caffeine.build();
      provider = new FitnessProviderRecord(parametricFunctionals);
    }

    @Override
    public double dataErrorNormBase() {
      return provider.dataErrorNormBase();
    }

    @Override
    public Residual applyCached(Model model) {
      Model rounded = model.round();
      Residual cached = residualCache.get(rounded, provider::applyCached);
      if (Residual.MAX.equals(cached)) {
        residualCache.invalidate(rounded);
        return Residual.MAX;
      }
      return cached;
    }

    @Override
    public Residual apply(Model model) {
      Residual precise = provider.apply(model);
      if (!Residual.MAX.equals(precise)) {
        Model rounded = model.round();
        if (residualCache.getIfPresent(rounded) == null) {
          residualCache.put(rounded, precise);
        }
      }
      return precise;
    }

    @Override
    public Model toAbsolute(Model model) {
      CacheStats stats = residualCache.stats();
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
      return residualCache.asMap().keySet().stream()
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
