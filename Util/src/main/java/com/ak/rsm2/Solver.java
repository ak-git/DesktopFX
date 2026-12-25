package com.ak.rsm2;

import com.ak.util.Builder;
import com.ak.util.Metrics;
import com.ak.util.Numbers;
import com.ak.util.Strings;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import io.jenetics.*;
import io.jenetics.engine.*;
import io.jenetics.util.ISeq;
import org.apache.commons.math4.legacy.analysis.MultivariateFunction;
import org.apache.commons.math4.legacy.analysis.interpolation.AkimaSplineInterpolator;
import org.apache.commons.math4.legacy.analysis.interpolation.UnivariateInterpolator;
import org.apache.commons.math4.legacy.exception.TooManyEvaluationsException;
import org.apache.commons.math4.legacy.optim.InitialGuess;
import org.apache.commons.math4.legacy.optim.MaxEval;
import org.apache.commons.math4.legacy.optim.PointValuePair;
import org.apache.commons.math4.legacy.optim.SimpleValueChecker;
import org.apache.commons.math4.legacy.optim.nonlinear.scalar.GoalType;
import org.apache.commons.math4.legacy.optim.nonlinear.scalar.ObjectiveFunction;
import org.apache.commons.math4.legacy.optim.nonlinear.scalar.noderiv.NelderMeadTransform;
import org.apache.commons.math4.legacy.optim.nonlinear.scalar.noderiv.Simplex;
import org.apache.commons.math4.legacy.optim.nonlinear.scalar.noderiv.SimplexOptimizer;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.DoubleBinaryOperator;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.DoubleStream;
import java.util.stream.Stream;

public sealed interface Solver {
  record Solution(FitnessProvider.Alpha alpha, FitnessProvider.Fitness fitness, Model model) {
    public Solution {
      Objects.requireNonNull(alpha);
      Objects.requireNonNull(fitness);
      Objects.requireNonNull(model);
    }

    @Override
    public String toString() {
      return "Solution{%s; %s; %s}".formatted(alpha, fitness, model);
    }
  }

  Collection<Solution> solve(double... alphas);

  Solution solve();

  static <M extends TetrapolarMeasurement> Step1<M> of(double base, Metrics.Length units) {
    return new SolverBuilder<>(base, units);
  }

  sealed interface Step1<M extends TetrapolarMeasurement> {
    Step2<M> system1x3(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);

    Step2<M> system1x2(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);
  }

  sealed interface Step2<M extends TetrapolarMeasurement> {
    Step4<M> system5x3(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);

    Step3 system1x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);
  }

  sealed interface Step3 {
    Builder<Solver> origin(Function<Stream<ElectrodeSystem.Inexact>, Model> modelFunction);
  }

  sealed interface Step4<M extends TetrapolarMeasurement> extends Step3 {
    Step5<M> system2x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);
  }

  sealed interface Step5<M extends TetrapolarMeasurement> extends Step3 {
    Step3 system6x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction);
  }

  final class SolverBuilder<M extends TetrapolarMeasurement> implements Step1<M>, Step2<M>, Step4<M>, Step5<M>, Builder<Solver> {
    private static final double STOP_FITNESS = 1.0e-6;

    private record NelderMeadRefiner(Model origin,
                                     Function<Model, FitnessProvider.Fitness> fitness) implements UnaryOperator<Solution> {
      private static final Logger LOGGER = LoggerFactory.getLogger(NelderMeadRefiner.class);
      private static final int MAX_SIMPLEX_EVALUATIONS = 1 << 10;

      private NelderMeadRefiner(Model origin, Function<Model, FitnessProvider.Fitness> fitness) {
        this.origin = Objects.requireNonNull(origin);
        this.fitness = Objects.requireNonNull(fitness);
      }

      @Override
      public Solution apply(Solution current) {
        Model model = switch (current.model) {
          case Model.Layer2Model.Relative(K k, double h) when origin instanceof Model.Layer2Model.Relative(
              K kExt, double hExt
          ) -> {
            double kMin = Math.min(kExt.value(), 0);
            double kMax = Math.max(0, kExt.value());
            double[] init = {k.value(), h};
            double[] steps = {
                directedStep(init[0], kMin, kMax, 0.05),
                directedStep(init[1], 0, hExt, hExt / 50.0)
            };
            double[] opt = optimizeNelderMead(point -> {
              if (point[0] < kMin || point[0] > kMax || point[1] < 0 || point[1] > hExt) {
                return Double.POSITIVE_INFINITY;
              }
              return fitness.apply(new Model.Layer2Model.Relative(K.of(point[0]), point[1])).value();
            }, init, steps);
            yield new Model.Layer2Model.Relative(K.of(opt[0]), opt[1]);
          }
          case Model.Layer2DhModel.Relative(Model.Layer2Model.Relative(K k, double h), double dh)
              when origin instanceof Model.Layer2DhModel.Relative(Model.Layer2Model.Relative l2Ext, double dhExt) -> {
            double kMin = Math.min(l2Ext.k().value(), 0);
            double kMax = Math.max(0, l2Ext.k().value());
            double dhMin = Math.min(dhExt, 0);
            double dhMax = Math.max(0, dhExt);
            double[] init = {k.value(), h, dh};
            double[] steps = {
                directedStep(init[0], kMin, kMax, 0.05),
                directedStep(init[1], 0, l2Ext.h(), l2Ext.h() / 50.0),
                directedStep(init[2], dhMin, dhMax, Math.abs(dhExt) / 50.0)
            };
            double[] opt = optimizeNelderMead(point -> {
              if (point[0] < kMin || point[0] > kMax ||
                  point[1] < 0 || point[1] > l2Ext.h() ||
                  point[2] < dhMin || point[2] > dhMax) {
                return Double.POSITIVE_INFINITY;
              }
              return fitness.apply(new Model.Layer2DhModel.Relative(K.of(point[0]), point[1], point[2])).value();
            }, init, steps);
            yield new Model.Layer2DhModel.Relative(K.of(opt[0]), opt[1], opt[2]);
          }
          case Model.Layer3DhModel.Relative(Model.Layer3Model.Relative(K k1, K k2, double hStep, Model.P p), Model.P dp)
              when origin instanceof Model.Layer3DhModel.Relative(Model.Layer3Model.Relative l3Ext, _) -> {
            double k1Min = Math.min(l3Ext.k1().value(), 0);
            double k1Max = Math.max(0, l3Ext.k1().value());
            double k2Min = Math.min(l3Ext.k2().value(), 0);
            double k2Max = Math.max(0, l3Ext.k2().value());
            double[] init = {k1.value(), k2.value(), p.p1(), p.p2mp1()};
            double[] steps = {
                directedStep(init[0], k1Min, k1Max, 0.05),
                directedStep(init[1], k2Min, k2Max, 0.05),
                3.0,
                3.0
            };
            double[] opt = optimizeNelderMead(point -> {
              if (point[0] < k1Min || point[0] > k1Max ||
                  point[1] < k2Min || point[1] > k2Max ||
                  point[2] < 1 || point[2] > l3Ext.p().p1() ||
                  point[3] < 1 || point[3] > l3Ext.p().p2mp1()) {
                return Double.POSITIVE_INFINITY;
              }
              return fitness.apply(new Model.Layer3DhModel.Relative(
                  new Model.Layer3Model.Relative(K.of(point[0]), K.of(point[1]), hStep, new Model.P(point[2], point[3])), dp)).value();
            }, init, steps);
            yield new Model.Layer3DhModel.Relative(
                new Model.Layer3Model.Relative(K.of(opt[0]), K.of(opt[1]), hStep, new Model.P(opt[2], opt[3])), dp);
          }
          default -> current.model;
        };
        return new Solution(current.alpha, fitness.apply(model), model);
      }

      private static double directedStep(double value, double min, double max, double step) {
        double s = Math.min(step, (max - min) / 10.0);
        if (s <= 0.0) {
          return 1.0e-6;
        }
        return (value + s > max) ? -s : s;
      }

      private static double[] optimizeNelderMead(MultivariateFunction function, double[] initialGuess, double[] initialSteps) {
        double[] bestPoint = initialGuess.clone();
        double[] bestValue = {Double.POSITIVE_INFINITY};
        LongAdder evaluations = new LongAdder();

        MultivariateFunction trackedFunction = point -> {
          evaluations.increment();
          double val = function.value(point);
          if (val < bestValue[0]) {
            bestValue[0] = val;
            System.arraycopy(point, 0, bestPoint, 0, point.length);
          }
          return val;
        };

        try {
          PointValuePair pair = new SimplexOptimizer(
              new SimpleValueChecker(STOP_FITNESS * 10.0, STOP_FITNESS)
          ).optimize(
              new MaxEval(MAX_SIMPLEX_EVALUATIONS),
              new ObjectiveFunction(trackedFunction),
              GoalType.MINIMIZE,
              Simplex.alongAxes(initialSteps),
              new NelderMeadTransform(),
              new InitialGuess(initialGuess)
          );
          LOGGER.atDebug().addKeyValue("evaluations", evaluations::toString).log(() -> Arrays.toString(pair.getPoint()));
          return pair.getPoint();
        }
        catch (TooManyEvaluationsException e) {
          LOGGER.atDebug().log(e::getMessage);
          return bestPoint;
        }
      }
    }

    private static final class GeneticSolver implements Solver {
      private static final Logger LOGGER = LoggerFactory.getLogger(GeneticSolver.class);
      private final int size;
      /**
       * Элита измеряется долей от популяции.
       * Эмпирическое правило для сложных многопараметрических задач: элита должна составлять от 0.5% до 1% от размера популяции.
       * При N = 1024 -> 1024 * 0.006 = 6 особей.
       * При N = 4096 -> 4096 * 0.006 = 25 особей.
       */
      private final int eliteSize;
      /**
       * Жесткий турнирный селектор для родителей.
       * В теории рост размера турнира должен быть логарифмическим относительно роста популяции.
       * Полноразмерный перебор по степеням двойки дает базовую скорость отбора.
       * Двоичный логарифм отражает «глубину» деления популяции.
       * Вычитание константы 5 удерживает турнир в рамках безопасного диапазона интенсивности (от 2 до 10):
       * При N = 1024 : 5 особей.
       * При N = 4096 : 7 особей.
       * При N = 16384 : 9 особей (для сверхбольших популяций).
       */
      private final int parentSize;
      /**
       * Мягкий турнирный селектор для оставшейся части выживающих особей.
       * Селектор потомков всегда должен быть мягче, чем родительский, чтобы сохранять новые мутации.
       * На практике его размер берут как половину или около того от турнира родителей, но не ниже двух.
       * Формула обеспечивает плавный шаг отставания от родительского турнира:
       * При k = 5 : 4 особи.
       * При k = 7 : 5 особей.
       */
      private final int offspringSize;
      private final FitnessProvider fitnessProvider;
      private final Model origin;
      private final InvertibleCodec<Model, AnyGene<Number>> modelFactory;
      private final Cache<FitnessProvider.Alpha, Solution> alphaCache = Caffeine.newBuilder().maximumSize(1 << 6).build();
      private @Nullable ISeq<Phenotype<AnyGene<Number>, Double>> resetPopulation;
      private @Nullable Model minMisfitModel;
      private double minMisfit = Double.POSITIVE_INFINITY;

      private GeneticSolver(FitnessProvider fitnessProvider, Model origin, int size) {
        this.fitnessProvider = Objects.requireNonNull(fitnessProvider);
        this.origin = origin;
        this.size = size;
        eliteSize = Math.max(2, (int) Math.floor(size * 0.006 / 3.0));
        parentSize = Math.max(2, (int) (StrictMath.log(size) / StrictMath.log(2.0)) - 5);
        offspringSize = Math.max(4, (int) Math.floor(parentSize * 0.6) + 1);
        modelFactory = switch (origin) {
          case Model.Layer2Model.Relative(K kExtremal, double hExtremal) -> InvertibleCodec.of(
              () -> Genotype.of(
                  AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(Math.min(kExtremal.value(), 0), Math.max(0, kExtremal.value()))),
                  AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(0, hExtremal))
              ),
              chromosomes -> new Model.Layer2Model.Relative(
                  K.of(chromosomes.get(0).gene().allele().doubleValue()),
                  round6(chromosomes.get(1).gene().allele().doubleValue())
              ),
              model -> {
                if (model instanceof Model.Layer2Model.Relative(K k, double h)) {
                  return Genotype.of(AnyChromosome.of(k::value), AnyChromosome.of(() -> h));
                }
                else {
                  throw new IllegalArgumentException("Unexpected value: " + model);
                }
              }
          );
          case Model.Layer2DhModel.Relative(Model.Layer2Model.Relative layer2Extremal, double dhExtremal) ->
              InvertibleCodec.of(
                  () -> Genotype.of(
                      AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(
                          Math.min(layer2Extremal.k().value(), 0), Math.max(0, layer2Extremal.k().value()))),
                      AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(0, layer2Extremal.h())),
                      AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(Math.min(dhExtremal, 0), Math.max(0, dhExtremal)))
                  ),
                  chromosomes -> new Model.Layer2DhModel.Relative(
                      K.of(round3(chromosomes.get(0).gene().allele().doubleValue())),
                      round6(chromosomes.get(1).gene().allele().doubleValue()),
                      round6(chromosomes.get(2).gene().allele().doubleValue())
                  ),
                  model -> {
                    if (model instanceof Model.Layer2DhModel.Relative(
                        Model.Layer2Model.Relative layer2Relative, double dh
                    )) {
                      return Genotype.of(
                          AnyChromosome.of(() -> layer2Relative.k().value()),
                          AnyChromosome.of(layer2Relative::h),
                          AnyChromosome.of(() -> dh)
                      );
                    }
                    else {
                      throw new IllegalArgumentException("Unexpected value: " + model);
                    }
                  });
          case Model.Layer3Model.Relative layer3Relative ->
              throw new IllegalArgumentException("Unexpected value: " + layer3Relative);
          case Model.Layer3DhModel.Relative(Model.Layer3Model.Relative layer3Extremal, Model.P dpExtremal) ->
              InvertibleCodec.of(
                  () -> {
                    int nextP1 = ThreadLocalRandom.current().nextInt(1, layer3Extremal.p().p1() + 1);
                    int nextDP1 = ThreadLocalRandom.current().nextInt(0, dpExtremal.p1() + 1);
                    return Genotype.of(
                        AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(
                            Math.min(layer3Extremal.k1().value(), 0), Math.max(0, layer3Extremal.k1().value()))),
                        AnyChromosome.of(() -> ThreadLocalRandom.current().nextDouble(
                            Math.min(layer3Extremal.k2().value(), 0), Math.max(0, layer3Extremal.k2().value()))),
                        AnyChromosome.of(() -> nextP1),
                        AnyChromosome.of(() -> ThreadLocalRandom.current().nextInt(nextP1, layer3Extremal.p().p2mp1() + 1)),
                        AnyChromosome.of(() -> nextDP1),
                        AnyChromosome.of(() -> ThreadLocalRandom.current().nextInt(nextDP1, dpExtremal.p2mp1() + 1))
                    );
                  },
                  chromosomes -> {
                    Model.Layer3Model.Relative layer3Relative = new Model.Layer3Model.Relative(
                        K.of(round3(chromosomes.get(0).gene().allele().doubleValue())),
                        K.of(round3(chromosomes.get(1).gene().allele().doubleValue())),
                        layer3Extremal.hStep(),
                        new Model.P(chromosomes.get(2).gene().allele().intValue(), chromosomes.get(3).gene().allele().intValue())
                    );
                    int dp1 = chromosomes.get(4).gene().allele().intValue();
                    int dp2mp1 = chromosomes.get(5).gene().allele().intValue();
                    return new Model.Layer3DhModel.Relative(layer3Relative, new Model.P(dp1, dp2mp1));
                  },
                  model -> {
                    if (model instanceof Model.Layer3DhModel.Relative(Model.Layer3Model.Relative layer3, Model.P dp)) {
                      return Genotype.of(
                          AnyChromosome.of(() -> layer3.k1().value()),
                          AnyChromosome.of(() -> layer3.k2().value()),
                          AnyChromosome.of(() -> layer3.p().p1()),
                          AnyChromosome.of(() -> layer3.p().p2mp1()),
                          AnyChromosome.of(dp::p1),
                          AnyChromosome.of(dp::p2mp1)
                      );
                    }
                    else {
                      throw new IllegalArgumentException("Unexpected value: " + model);
                    }
                  });
          default -> throw new IllegalArgumentException("Unexpected value: " + origin);
        };
      }

      private static double round3(double x) {
        return BigDecimal.valueOf(x).setScale(3, RoundingMode.HALF_EVEN).doubleValue();
      }

      private static double round6(double x) {
        return BigDecimal.valueOf(x).setScale(6, RoundingMode.HALF_EVEN).doubleValue();
      }

      private static Object geometryKey(Model model) {
        if (model instanceof Model.Layer3DhModel.Relative(_, Model.P dp)) {
          return dp;
        }
        else {
          return model;
        }
      }

      private Solution innerSolve(FitnessProvider.Alpha alpha) {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
          Function<Model, FitnessProvider.Fitness> fitness = fitnessProvider.apply(alpha);
          @Nullable EvolutionResult<AnyGene<Number>, Double> evolutionState = null;
          NelderMeadRefiner refiner = new NelderMeadRefiner(origin, fitness);
          Solution bestSolution = minMisfitModel == null
              ? new Solution(alpha, FitnessProvider.Fitness.MAX, new Model.Empty())
              : refiner.apply(new Solution(alpha, fitness.apply(minMisfitModel), minMisfitModel));
          double previousEpochFitness = Double.POSITIVE_INFINITY;
          int stagnantEpochs = 0;
          final double maxMutation = 1.0 / Math.E;
          final double minMutation = 0.10;
          final double decayFactor = 0.9;

          for (int epoch = 0, totalEpochs = 1 << 4; epoch < totalEpochs; epoch++) {
            double mutationRate = minMutation + (maxMutation - minMutation) * StrictMath.pow(decayFactor, epoch);
            Engine<AnyGene<Number>, Double> engine = Engine.builder(model -> fitness.apply(model).value(), modelFactory)
                .populationSize(size)
                .optimize(Optimize.MINIMUM)
                .executor(executor)
                .survivorsSelector(new EliteSelector<>(eliteSize))
                .selector(new TournamentSelector<>(parentSize))
                .offspringSelector(new TournamentSelector<>(offspringSize))
                .alterers(new Mutator<>(mutationRate), new UniformCrossover<>(0.3))
                .build();

            // 1. Популяция крутится естественным путем (Дарвинизм)
            evolutionState = createEvolutionStream(engine, evolutionState).limit(1 << 6)
                .reduce((_, second) -> second).orElseThrow();
            // Использовать resetPopulation только на одной эпохе
            resetPopulation = null;

            // 2. Отбираем топ-5 уникальных геометрий только для внешней проверки
            List<Solution> topDistinctCandidates = selectTopDistinctCandidates(evolutionState, alpha, fitness);

            // 3. Нелдер-Мид ищет лучший оптимум ТОЛЬКО для внешнего трекинга bestSolution
            bestSolution = refineCandidates(topDistinctCandidates, bestSolution, refiner);

            if (previousEpochFitness - bestSolution.fitness.value() < STOP_FITNESS) {
              stagnantEpochs++;
            }
            else {
              stagnantEpochs = 0;
              previousEpochFitness = bestSolution.fitness.value();
            }

            LOGGER.atDebug().addKeyValue("Эпоха", "%02d/%02d".formatted(epoch + 1, totalEpochs))
                .addKeyValue("Поколение", "%03d".formatted(evolutionState.generation()))
                .addKeyValue("topCandidates", topDistinctCandidates::size)
                .addKeyValue("Мутация", "%04.1f %%".formatted(mutationRate * 100))
                .log(Objects.requireNonNull(bestSolution)::toString);

            if (bestSolution.fitness.value() < STOP_FITNESS) {
              break;
            }

            // Стагнация: fitness не улучшается — сброс после половины эпох
            if (epoch > totalEpochs / 2 - 1 && stagnantEpochs > 4) {
              resetPopulation = Stream.generate(
                      () -> Phenotype.<AnyGene<Number>, Double>of(modelFactory.encoding().newInstance(), 0))
                  .limit(size)
                  .collect(ISeq.toISeq());
              stagnantEpochs = 0;
              previousEpochFitness = Double.POSITIVE_INFINITY;
            }
          }

          if (bestSolution.fitness().misfit() < minMisfit) {
            minMisfit = bestSolution.fitness().misfit();
            minMisfitModel = bestSolution.model();
          }
          resetPopulation = updateResetPopulation(bestSolution, Objects.requireNonNull(evolutionState));

          if (bestSolution.model instanceof Model.Layer2Model.Relative layer2Model) {
            Model.Layer2Model.RelativeWithErrors relativeWithErrors = calculateErrors(
                layer2Model, fitnessProvider.dataErrorNormBase(),
                (k, h) -> fitness.apply(new Model.Layer2Model.Relative(K.of(k), h)).misfit()
            );
            bestSolution = new Solution(bestSolution.alpha, bestSolution.fitness, relativeWithErrors);
          }
          LOGGER.atInfo().log(bestSolution::toString);
          return new Solution(bestSolution.alpha, bestSolution.fitness, fitnessProvider.toAbsolute(bestSolution.model));
        }
      }

      private EvolutionStream<AnyGene<Number>, Double> createEvolutionStream(
          EvolutionStreamable<AnyGene<Number>, Double> engine,
          @Nullable EvolutionResult<AnyGene<Number>, Double> evolutionState) {
        if (resetPopulation != null) {
          return engine.stream(resetPopulation);
        }
        if (evolutionState != null) {
          return engine.stream(evolutionState.population(), evolutionState.generation());
        }
        return engine.stream();
      }

      private List<Solution> selectTopDistinctCandidates(EvolutionResult<AnyGene<Number>, Double> evolutionState,
                                                         FitnessProvider.Alpha alpha,
                                                         Function<Model, FitnessProvider.Fitness> fitness) {
        List<Solution> topDistinctCandidates = evolutionState.population().stream()
            .map(p -> {
              Model m = modelFactory.decode(p.genotype());
              return new Solution(alpha, fitness.apply(m), m);
            })
            .filter(s -> Double.isFinite(s.fitness.value()))
            .sorted(Comparator.comparingDouble(s -> s.fitness.value()))
            .collect(Collectors.collectingAndThen(
                Collectors.toMap(
                    s -> geometryKey(s.model),
                    Function.identity(),
                    (s1, _) -> s1,
                    LinkedHashMap::new
                ),
                m -> m.values().stream().limit(5).toList()
            ));

        if (topDistinctCandidates.isEmpty()) {
          LOGGER.atInfo().log(() -> "No top distinct candidates found");
        }
        else {
          LOGGER.atDebug().addKeyValue("topCandidates", topDistinctCandidates::size)
              .addKeyValue("topFitness", topDistinctCandidates.getFirst().fitness)
              .log(() ->
                  topDistinctCandidates.stream().map(s -> geometryKey(s.model).toString())
                      .collect(Collectors.joining(Strings.SEMICOLON))
              );
        }
        return topDistinctCandidates;
      }

      private static Solution refineCandidates(Iterable<Solution> candidates, Solution currentBest, NelderMeadRefiner refiner) {
        Solution bestSolution = currentBest;
        for (Solution candidate : candidates) {
          // Стартовая точка — сам кандидат
          bestSolution = tryRefine(candidate, bestSolution, refiner);

          // Вариации: 3 случайных смещения непрерывных параметров
          for (int i = 0; i < 3; i++) {
            Solution perturbed = perturbCandidate(candidate);
            bestSolution = tryRefine(perturbed, bestSolution, refiner);
          }
        }
        return bestSolution;
      }

      private static Solution tryRefine(Solution candidate, Solution currentBest, NelderMeadRefiner refiner) {
        Solution refined = refiner.apply(candidate);
        return refined.fitness.value() < currentBest.fitness.value() ? refined : currentBest;
      }

      private static Solution perturbCandidate(Solution candidate) {
        Model model = candidate.model;
        if (model instanceof Model.Layer3DhModel.Relative(Model.Layer3Model.Relative l3, Model.P dp)) {
          double dk1 = Math.abs(l3.k1().value()) * 0.1;
          double dk2 = Math.abs(l3.k2().value()) * 0.1;
          model = new Model.Layer3DhModel.Relative(
              new Model.Layer3Model.Relative(
                  K.of(l3.k1().value() + ThreadLocalRandom.current().nextDouble(-dk1, dk1)),
                  K.of(l3.k2().value() + ThreadLocalRandom.current().nextDouble(-dk2, dk2)),
                  l3.hStep(),
                  l3.p()
              ),
              dp
          );
        }
        return new Solution(candidate.alpha, candidate.fitness, model);
      }

      private ISeq<Phenotype<AnyGene<Number>, Double>> updateResetPopulation(Solution bestSolution, EvolutionResult<AnyGene<Number>, Double> evolutionState) {
        Phenotype<AnyGene<Number>, Double> refinedPhenotype = Phenotype.of(modelFactory.encode(bestSolution.model()), 0);
        var survivors = Stream.concat(
            Stream.generate(() -> refinedPhenotype).limit(eliteSize),
            evolutionState.population().stream()
                .map(p -> Phenotype.<AnyGene<Number>, Double>of(p.genotype(), 0))
                .distinct()
                .limit(eliteSize)
        );
        return Stream.concat(
                survivors,
                Stream.generate(() -> Phenotype.<AnyGene<Number>, Double>of(modelFactory.encoding().newInstance(), 0))
            )
            .limit(size).collect(ISeq.toISeq());
      }

      /**
       * Вычисление абсолютных погрешностей k и h по Гессиану.
       *
       * @param bestModel     найденная модель Layer2Relative
       * @param dataErrorNorm априорная погрешность данных (например, fitnessProvider.dataErrorNormBase())
       * @param misfitFn      функция вычисления невязки misfit(k, h)
       *                      (например: (k, h) -> fitness.apply(new Model.Layer2Relative(K.of(k), h)).misfit())
       */
      private static Model.Layer2Model.RelativeWithErrors calculateErrors(
          Model.Layer2Model.Relative bestModel, double dataErrorNorm, DoubleBinaryOperator misfitFn) {
        double k = bestModel.k().value();
        double h = bestModel.h();

        // Оптимальные шаги численного дифференцирования
        double epsK = Math.clamp(0.2 * (1.0 - Math.abs(k)), 1.0e-6, 1.0e-3);
        double epsH = Math.clamp(h * 1.0e-3, 1.0e-6, h * 0.5);

        // 1. Центр: M0
        double m0 = misfitFn.applyAsDouble(k, h);

        // 2. Крест: смещения по отдельным координатам
        double mKp = misfitFn.applyAsDouble(k + epsK, h);
        double mKm = misfitFn.applyAsDouble(k - epsK, h);
        double mHp = misfitFn.applyAsDouble(k, h + epsH);
        double mHm = misfitFn.applyAsDouble(k, h - epsH);

        double hKK = (mKp - 2.0 * m0 + mKm) / (epsK * epsK);
        double hHH = (mHp - 2.0 * m0 + mHm) / (epsH * epsH);

        // 3. Углы: смешанные производные
        double mPP = misfitFn.applyAsDouble(k + epsK, h + epsH);
        double mPM = misfitFn.applyAsDouble(k + epsK, h - epsH);
        double mMP = misfitFn.applyAsDouble(k - epsK, h + epsH);
        double mMM = misfitFn.applyAsDouble(k - epsK, h - epsH);

        double hKH = (mPP - mPM - mMP + mMM) / (4.0 * epsK * epsH);

        // 4. Анализ выпуклости
        double denom = hKK * hHH;
        if (hKK <= 0.0 || hHH <= 0.0 || denom <= 0.0) {
          // При вырождении или овраге используем диагональную оценку
          double dK = hKK > 0.0 ? Math.sqrt(2.0 * dataErrorNorm / hKK) : Double.NaN;
          double dH = hHH > 0.0 ? Math.sqrt(2.0 * dataErrorNorm / hHH) : Double.NaN;
          return new Model.Layer2Model.RelativeWithErrors(new ModelParam.K(k, dK), new ModelParam.H(h, dH), Double.NaN);
        }

        double corr = Math.clamp(-hKH / Math.sqrt(denom), -1.0, 1.0);

        // Регуляризация Марквардта (H + lambda * diag(H)) для устойчивости при сильной корреляции
        double lambda = Math.abs(corr) > 0.95 ? 0.05 : 0.0;
        double hKKReg = hKK * (1.0 + lambda);
        double hHHReg = hHH * (1.0 + lambda);
        double detReg = hKKReg * hHHReg - hKH * hKH;

        double deltaK = Math.sqrt(2.0 * dataErrorNorm * hHHReg / Math.max(detReg, 1.0e-12));
        double deltaH = Math.sqrt(2.0 * dataErrorNorm * hKKReg / Math.max(detReg, 1.0e-12));

        return new Model.Layer2Model.RelativeWithErrors(new ModelParam.K(k, deltaK), new ModelParam.H(h, deltaH), corr);
      }

      private Solution solve(double alpha) {
        return alphaCache.get(new FitnessProvider.Alpha(alpha), this::innerSolve);
      }

      @Override
      public Collection<Solution> solve(double... alphas) {
        return DoubleStream.of(alphas).mapToObj(this::solve).toList();
      }

      @Override
      public Solution solve() {
        double dataErrorNormBase = fitnessProvider.dataErrorNormBase();
        double dataErrorNormShift = solve(0.0).fitness().misfit();
        double dataErrorNorm = dataErrorNormBase + dataErrorNormShift;
        LOGGER.atInfo()
            .addKeyValue("data Error Norm Base", () -> "%.4f".formatted(dataErrorNormBase))
            .addKeyValue("data Error Norm Shift", () -> "%.4f".formatted(dataErrorNormShift))
            .addKeyValue("target misfit", () -> "%.4f".formatted(dataErrorNorm))
            .log("");

        Collection<Solution> solutions = solve(
            DoubleStream.concat(DoubleStream.of(0.0), Numbers.rangeLog(0.01, 1.0, 7)).toArray()).stream()
            .sorted(Comparator.comparingDouble(s -> s.fitness.value())).toList();

        UnivariateInterpolator interpolator = new AkimaSplineInterpolator(true);
        double[] x = solutions.stream().mapToDouble(s -> s.fitness.misfit()).toArray();
        double[] y = solutions.stream().mapToDouble(s -> s.alpha.value()).toArray();

        double alpha = interpolator.interpolate(x, y).value(dataErrorNorm);
        LOGGER.atInfo().log(() -> new FitnessProvider.Alpha(alpha).toString());
        return solve(alpha);
      }
    }

    private final double base;
    private final Metrics.Length units;
    private final Collection<ParametricFunctional> parametricFunctionals = new ArrayList<>();
    private @Nullable Model origin;

    public SolverBuilder(double base, Metrics.Length units) {
      if (base > 0) {
        this.base = base;
      }
      else {
        throw new IllegalArgumentException("base = %f must be positive".formatted(base));
      }
      this.units = Objects.requireNonNull(units);
    }

    @Override
    public Step2<M> system1x3(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(1, 3, builderFunction);
      return this;
    }

    @Override
    public Step2<M> system1x2(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(1, 2, builderFunction);
      return this;
    }

    @Override
    public Step4<M> system5x3(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(5, 3, builderFunction);
      return this;
    }

    @Override
    public Step3 system1x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(1, 4, builderFunction);
      return this;
    }

    @Override
    public Step5<M> system2x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(2, 4, builderFunction);
      return this;
    }

    @Override
    public Step3 system6x4(Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      addSystem(6, 4, builderFunction);
      return this;
    }

    @Override
    public Builder<Solver> origin(Function<Stream<ElectrodeSystem.Inexact>, Model> modelFunction) {
      origin = modelFunction.apply(parametricFunctionals.stream().map(ParametricFunctional::system));
      return this;
    }

    private void addSystem(int factorFirst, int factorLast, Function<TetrapolarMeasurement.Step1, Builder<M>> builderFunction) {
      parametricFunctionals.add(
          ParametricFunctional.builder(units)
              .system(s -> s.tetrapolar(base * factorFirst, base * factorLast).absError(0.1))
              .measurements(_ -> builderFunction.apply(TetrapolarMeasurement.builder()))
              .build()
      );
    }

    @Override
    public Solver build() {
      return new GeneticSolver(
          new FitnessProvider.FitnessProviderRecord(parametricFunctionals), Objects.requireNonNull(origin), 1 << 10
      );
    }
  }
}
