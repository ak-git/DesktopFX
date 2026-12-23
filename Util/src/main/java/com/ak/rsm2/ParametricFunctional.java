package com.ak.rsm2;

import com.ak.util.Builder;
import com.ak.util.Metrics;
import com.ak.util.Numbers;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.stream.DoubleStream;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static java.lang.StrictMath.log;
import static java.lang.StrictMath.log1p;

public sealed interface ParametricFunctional extends ModelConverter {
  enum Regularization {
    ZERO_MAX_LOG
  }

  double dataErrorNorm();

  double dataErrorNormShared();

  ToDoubleFunction<Model> misfit();

  ToDoubleFunction<Model> misfitShared();

  ToDoubleFunction<Model> regularization(Regularization regularization);

  ElectrodeSystem.Inexact system();

  @Override
  default Model toAbsolute(Model model) {
    return model;
  }

  sealed interface Step1<M extends TetrapolarMeasurement> {
    Step2<M> system(Function<ElectrodeSystem.Step1, Builder<ElectrodeSystem.Inexact>> builderFunction);
  }

  sealed interface Step2<M extends TetrapolarMeasurement> {
    Builder<ParametricFunctional> measurements(Function<TetrapolarMeasurement.Step1, Builder<? extends M>> builderFunction);
  }

  static <M extends TetrapolarMeasurement> Step1<M> builder(Metrics.Length units) {
    return new ParametricFunctionalBuilder<>(units);
  }

  final class ParametricFunctionalBuilder<M extends TetrapolarMeasurement> implements Step1<M>, Step2<M>, Builder<ParametricFunctional> {
    private abstract static sealed class AbstractParametricFunctional<M extends TetrapolarMeasurement> implements ParametricFunctional {
      private final ElectrodeSystem.Inexact system;
      private final M measurement;

      private AbstractParametricFunctional(ElectrodeSystem.Inexact system, M measurement) {
        this.system = Objects.requireNonNull(system);
        this.measurement = Objects.requireNonNull(measurement);
      }

      @Override
      public final ElectrodeSystem.Inexact system() {
        return system;
      }

      protected final M measurement() {
        return measurement;
      }

      protected final double regularization(K k, double h) {
        double hMin = system.hMin(k);
        double hMax = system.hMax(k);
        if (hMin < h && h < hMax) {
          return Numbers.regularization(log(h), log(Math.max(hMin, Metrics.Length.MICRO.toSI(10.0))), log(hMax));
        }
        else {
          return Double.POSITIVE_INFINITY;
        }
      }

      protected final double regularization3(Model.Layer3Model.Relative model) {
        if (model.p().p1() < model.p().p2mp1()) {
          return regularization(model.k1(), model.p().p1() * model.hStep()) +
              regularization(model.k2(), model.p().pSum() * model.hStep());
        }
        else {
          return Double.POSITIVE_INFINITY;
        }
      }

      protected final double misfit(Model model, TetrapolarMeasurement m, double dh) {
        Resistivity.Step1 r = Resistivity.of(system);
        Resistivity.Apparent resistivity = r.apparent(model);
        double apparent = r.apparent(m.ohms());
        double derivativeApparentByPhi = r.apparent((m.ohmsDiff() / dh) / system.phiFactor());

        double v = switch (model) {
          case Model.Layer2Model.Relative _, Model.Layer2DhModel.Relative _, Model.Layer3DhModel.Relative _ ->
              log(resistivity.value() / apparent) - log(resistivity.derivative() / derivativeApparentByPhi);
          default -> throw new IllegalArgumentException("Unexpected value: " + model);
        };
        return Double.isFinite(v) ? Math.abs(v) : Double.POSITIVE_INFINITY;
      }

      @Override
      public final ToDoubleFunction<Model> misfitShared() {
        return model -> {
          double v = switch (model) {
            case Model.Layer2DhModel.Relative _, Model.Layer3DhModel.Relative _ -> {
              Resistivity.Step1 r = Resistivity.of(system);
              Resistivity.Apparent resistivity = r.apparent(model);
              double apparent = r.apparent(measurement.ohms());
              yield log(resistivity.value() / apparent);
            }
            default -> 0.0;
          };
          return Double.isFinite(v) ? v : Double.POSITIVE_INFINITY;
        };
      }

      @Override
      public double dataErrorNormShared() {
        return 0.0;
      }

      protected final Model toAbsolute(Model model, double dh) {
        Function<ElectrodeSystem.Inexact, double[]> shift = inexact -> {
          Resistivity.Step1 r = Resistivity.of(inexact);
          Resistivity.Apparent resistivity = r.apparent(model);
          double apparent = r.apparent(measurement().ohms());
          double derivativeApparentByPhi = r.apparent((measurement().ohmsDiff() / dh) / inexact.phiFactor());
          return new double[] {apparent / resistivity.value(), derivativeApparentByPhi / resistivity.derivative()};
        };

        double[] baseRho1 = shift.apply(system());
        double[] absError = Stream.of(Boolean.TRUE, Boolean.FALSE)
            .map(upOrDown -> {
              double[] doubles = shift.apply(system().shift(upOrDown));
              for (int i = 0; i < baseRho1.length; i++) {
                doubles[i] = Math.abs(doubles[i] - baseRho1[i]);
              }
              return doubles;
            })
            .reduce((doubles1, doubles2) -> {
              double[] doubles = new double[Math.max(doubles1.length, doubles2.length)];
              for (int i = 0; i < doubles.length; i++) {
                doubles[i] = Math.max(doubles1[i], doubles2[i]);
              }
              return doubles;
            })
            .orElseThrow();

        ModelParam.Rho1 rho1 = IntStream.range(0, baseRho1.length).mapToObj(i -> new ModelParam.Rho1(baseRho1[i], absError[i]))
            .reduce(Mergeable::merge).orElseThrow();

        if (model instanceof Model.Layer2Model.RelativeWithErrors(ModelParam.K k, ModelParam.H h, _)) {
          double baseRho2 = K.of(k.value()).getRho2(rho1.value());

          /// Как учесть $\Delta k$ и $\Delta \rho_1$ для $\rho_2$:
          /// Если считать наихудший случай, функция $\rho_2(\rho_1, k) = \rho_1 \frac{1+k}{1-k}$
          /// является монотонно возрастающей и по $\rho_1$, и по $k$ (для $k \in (-1, 1)$).
          /// Поэтому экстремумы $\rho_2$ достигаются на согласованных границах:
          /// - Максимум $\rho_2$: при $(\rho_1 + \Delta \rho_1)$ и $(k + \Delta k)$
          /// - Минимум $\rho_2$: при $(\rho_1 - \Delta \rho_1)$ и $(k - \Delta k)$
          /// Но тут можно перебирать и все комбинации
          double rho2AbsError = IntStream.of(-1, 1).boxed()
              .flatMap(a -> IntStream.of(-1, 1).mapToObj(b -> new int[] {a, b}))
              .mapToDouble(ab -> {
                K k12 = K.of(k.value() + ab[0] * k.absError());
                double rho2 = k12.getRho2(rho1.value() + ab[1] * rho1.absError());
                return Math.abs(rho2 - baseRho2);
              })
              .reduce(Double::max).orElseThrow();
          ModelParam.Rho2 rho2 = new ModelParam.Rho2(baseRho2, rho2AbsError);

          return new Model.Layer2Model.Absolute(rho1, rho2, h);
        }
        else if (model instanceof Model.Layer3DhModel.Relative(Model.Layer3Model.Relative relative, Model.P dp)) {
          ModelParam.Rho2 rho2 = new ModelParam.Rho2(relative.k1().getRho2(rho1.value()), 0.0);
          ModelParam.Rho3 rho3 = new ModelParam.Rho3(relative.k2().getRho2(rho2.value()), 0.0);
          ModelParam.H1 h1 = new ModelParam.H1(relative.hStep() * relative.p().p1(), 0.0);
          ModelParam.H2 h2 = new ModelParam.H2(relative.hStep() * relative.p().pSum(), 0.0);
          Model.Layer3Model.Absolute absolute = new Model.Layer3Model.Absolute(rho1, rho2, rho3, h1, h2);
          ModelParam.DH1 dh1 = new ModelParam.DH1(relative.hStep() * dp.p1(), 0.0);
          ModelParam.DH2 dh2 = new ModelParam.DH2(relative.hStep() * dp.pSum(), 0.0);
          return new Model.Layer3DhModel.Absolute(absolute, dh1, dh2);
        }
        else {
          return model;
        }
      }

      private static final class Diff extends AbstractParametricFunctional<TetrapolarMeasurement.Diff> {
        private Diff(ElectrodeSystem.Inexact system, TetrapolarMeasurement.Diff measurement) {
          super(system, measurement);
        }

        @Override
        public double dataErrorNorm() {
          return log1p(system().apparentRhoRelativeError());
        }

        @Override
        public ToDoubleFunction<Model> misfit() {
          return layer -> {
            if (Objects.requireNonNull(layer) instanceof Model.Layer2Model.Relative layer2Relative) {
              return misfit(layer2Relative, measurement(), measurement().hDiff());
            }
            throw new IllegalArgumentException("Unexpected value: " + layer);
          };
        }

        @Override
        public ToDoubleFunction<Model> regularization(Regularization regularization) {
          return switch (regularization) {
            case ZERO_MAX_LOG -> layer -> {
              if (Objects.requireNonNull(layer) instanceof Model.Layer2Model.Relative(K k, double h)) {
                return regularization(k, h);
              }
              throw new IllegalArgumentException("Unexpected value: " + layer);
            };
          };
        }

        @Override
        public Model toAbsolute(Model model) {
          return toAbsolute(model, measurement().hDiff());
        }
      }

      private abstract static sealed class AbstractDiffRelative<M extends TetrapolarMeasurement> extends AbstractParametricFunctional<M> {
        private AbstractDiffRelative(ElectrodeSystem.Inexact system, M measurement) {
          super(system, measurement);
        }

        @Override
        public final double dataErrorNorm() {
          return log1p(system().apparentRhoRelativeError());
        }

        @Override
        public ToDoubleFunction<Model> misfit() {
          return layer -> {
            if (Objects.requireNonNull(layer) instanceof Model.Layer2DhModel.Relative relative) {
              return misfit(relative, measurement(), relative.dh());
            }
            throw new IllegalArgumentException("Unexpected value: " + layer);
          };
        }
      }

      private static final class MaxDiffRelative extends AbstractDiffRelative<TetrapolarMeasurement.MaxDiff> {
        private MaxDiffRelative(ElectrodeSystem.Inexact system, TetrapolarMeasurement.MaxDiff measurement) {
          super(system, measurement);
        }

        @Override
        public double dataErrorNormShared() {
          return dataErrorNorm();
        }

        @Override
        public ToDoubleFunction<Model> misfit() {
          return layer -> switch (Objects.requireNonNull(layer)) {
            case Model.Layer2DhModel.Relative relative -> misfit(relative, measurement(), relative.dh());
            case Model.Layer3DhModel.Relative layer3RelativeDh ->
                misfit(layer3RelativeDh, measurement(), measurement().hDiffMax());
            default -> throw new IllegalArgumentException("Unexpected value: " + layer);
          };
        }

        @Override
        public ToDoubleFunction<Model> regularization(Regularization regularization) {
          return switch (regularization) {
            case ZERO_MAX_LOG -> layer -> switch (Objects.requireNonNull(layer)) {
              case Model.Layer2DhModel.Relative layer2Relative ->
                  regularization(layer2Relative.relative().k(), layer2Relative.relative().h()) +
                      Numbers.regularization(Math.abs(layer2Relative.dh()), 0, 2.0 * Math.abs(measurement().hDiffMax()));
              case Model.Layer3DhModel.Relative(Model.Layer3Model.Relative relative, Model.P dp) -> {
                if (dp.p1() < dp.p2mp1()) {
                  yield regularization3(relative) +
                      Numbers.regularization(dp.pSum(), 0, 2.0 * Math.abs(measurement().hDiffMax()) / relative.hStep());
                }
                else {
                  yield Double.POSITIVE_INFINITY;
                }
              }
              default -> throw new IllegalArgumentException("Unexpected value: " + layer);
            };
          };
        }

        @Override
        public Model toAbsolute(Model model) {
          return toAbsolute(model, measurement().hDiffMax());
        }
      }

      private static final class ZeroDiffRelative extends AbstractDiffRelative<TetrapolarMeasurement.ZeroDiff> {
        private ZeroDiffRelative(ElectrodeSystem.Inexact system, TetrapolarMeasurement.ZeroDiff measurement) {
          super(system, measurement);
        }

        @Override
        public ToDoubleFunction<Model> regularization(Regularization regularization) {
          return switch (regularization) {
            case ZERO_MAX_LOG -> layer -> {
              if (Objects.requireNonNull(layer) instanceof Model.Layer2DhModel.Relative(
                  Model.Layer2Model.Relative layer2Relative, double dh
              )) {
                return regularization(layer2Relative.k(), layer2Relative.h()) +
                    Numbers.regularization(dh, -Math.abs(measurement().hDiffZero()), Math.abs(measurement().hDiffZero()));
              }
              throw new IllegalArgumentException("Unexpected value: " + layer);
            };
          };
        }
      }

      private static final class TwoMaxDiffRelative extends AbstractParametricFunctional<TetrapolarMeasurement.TwoMaxDiff> {
        private TwoMaxDiffRelative(ElectrodeSystem.Inexact system, TetrapolarMeasurement.TwoMaxDiff measurement) {
          super(system, measurement);
        }

        @Override
        public double dataErrorNorm() {
          return log1p(system().apparentRhoRelativeError());
        }

        @Override
        public ToDoubleFunction<Model> misfit() {
          return layer -> {
            if (Objects.requireNonNull(layer) instanceof Model.Layer3DhModel.Relative model) {
              Model.Layer3Model.Relative relative = model.relative();
              Model.P dp = model.dp();
              if (relative.p().p1() < relative.p().p2mp1() && dp.p1() < dp.p2mp1()) {
                return DoubleStream.of(
                    misfit(model, measurement(), measurement().hDiffMax()),
                    misfit(model, measurement().next(), measurement().next().hDiffMax())
                ).reduce(StrictMath::hypot).orElseThrow();
              }
              else {
                return Double.POSITIVE_INFINITY;
              }
            }
            throw new IllegalArgumentException("Unexpected value: " + layer);
          };
        }

        @Override
        public ToDoubleFunction<Model> regularization(Regularization regularization) {
          return switch (regularization) {
            case ZERO_MAX_LOG -> layer -> {
              if (Objects.requireNonNull(layer) instanceof Model.Layer3DhModel.Relative(
                  Model.Layer3Model.Relative relative, _
              )) {
                return regularization3(relative);
              }
              throw new IllegalArgumentException("Unexpected value: " + layer);
            };
          };
        }
      }
    }

    private final Metrics.Length units;
    private ElectrodeSystem.@Nullable Inexact system;
    private @Nullable M measurement;

    private ParametricFunctionalBuilder(Metrics.Length units) {
      this.units = units;
    }

    @Override
    public Step2<M> system(Function<ElectrodeSystem.Step1, Builder<ElectrodeSystem.Inexact>> builderFunction) {
      system = builderFunction.apply(ElectrodeSystem.builder(units)).build();
      return this;
    }

    @Override
    public Builder<ParametricFunctional> measurements(Function<TetrapolarMeasurement.Step1, Builder<? extends M>> builderFunction) {
      measurement = builderFunction.apply(TetrapolarMeasurement.builder()).build();
      return this;
    }

    @Override
    public ParametricFunctional build() {
      ElectrodeSystem.Inexact s = Objects.requireNonNull(system);
      return switch (Objects.requireNonNull(measurement)) {
        case TetrapolarMeasurement.TwoMaxDiff twoMaxDiff ->
            new AbstractParametricFunctional.TwoMaxDiffRelative(s, twoMaxDiff);
        case TetrapolarMeasurement.MaxDiff maxDiffRelative ->
            new AbstractParametricFunctional.MaxDiffRelative(s, maxDiffRelative);
        case TetrapolarMeasurement.ZeroDiff zeroDiffRelative ->
            new AbstractParametricFunctional.ZeroDiffRelative(s, zeroDiffRelative);
        case TetrapolarMeasurement.Diff diff -> new AbstractParametricFunctional.Diff(s, diff);
        case TetrapolarMeasurement tetrapolarMeasurement ->
            throw new IllegalArgumentException("Unexpected value: " + tetrapolarMeasurement);
      };
    }
  }
}
