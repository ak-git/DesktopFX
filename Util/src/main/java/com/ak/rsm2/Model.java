package com.ak.rsm2;

import com.ak.math.ModelVariable;
import com.ak.util.Numbers;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public sealed interface Model extends Mergeable<Model> {
  @Override
  default Model merge(Model model) {
    throw new UnsupportedOperationException(model.toString());
  }

  record Empty() implements Model {
  }

  sealed interface Layer2Model extends Model {
    String LAYER_2_PREFIX = "Layer2{";

    record Relative(K k, double h) implements Layer2Model {
      public Relative {
        Objects.requireNonNull(k);
        if (h < 0) {
          throw new IllegalArgumentException("h = %f must be non-negative".formatted(h));
        }
      }

      @Override
      public String toString() {
        return Stream.of(ModelVariable.Name.K12.of(k.value()), ModelVariable.Name.H.of(h))
            .map(Objects::toString).collect(Collectors.joining("; ", LAYER_2_PREFIX, "}"));
      }
    }

    record RelativeWithErrors(ModelParam.K k, ModelParam.H h, double correlation) implements Layer2Model {
      public RelativeWithErrors {
        Objects.requireNonNull(k);
        Objects.requireNonNull(h);
        if (correlation < 0) {
          throw new IllegalArgumentException("correlation = %f must be non-negative".formatted(correlation));
        }
      }

      @Override
      public String toString() {
        return Stream.of(k, h, "r(k,h) = %.2f".formatted(correlation))
            .map(Objects::toString).collect(Collectors.joining("; ", LAYER_2_PREFIX, "}"));
      }
    }

    record Absolute(ModelParam.Rho1 rho1, ModelParam.Rho2 rho2, ModelParam.H h) implements Model {
      public Absolute {
        Objects.requireNonNull(rho1);
        Objects.requireNonNull(rho2);
        Objects.requireNonNull(h);
      }

      @Override
      public String toString() {
        return Stream.of(rho1, rho2, h).map(Objects::toString)
            .collect(Collectors.joining("; ", LAYER_2_PREFIX, "}"));
      }

      @Override
      public Model merge(Model model) {
        if (model instanceof Layer2Model.Absolute(
            ModelParam.Rho1 thatRho1, ModelParam.Rho2 thatRho2, ModelParam.H thatH
        )) {
          return new Absolute(rho1.merge(thatRho1), rho2.merge(thatRho2), h.merge(thatH));
        }
        else {
          return Model.super.merge(model);
        }
      }
    }
  }

  sealed interface Layer2DhModel extends Model {
    record Relative(Layer2Model.Relative relative, double dh) implements Layer2DhModel {
      public Relative {
        Objects.requireNonNull(relative);
      }

      public Relative(K k, double h, double dh) {
        this(new Layer2Model.Relative(k, h), dh);
      }

      @Override
      public String toString() {
        return Stream.of(relative, ModelVariable.Name.DH.of(dh))
            .map(Objects::toString).collect(Collectors.joining("; ", "{", "}"));
      }
    }
  }

  record P(int p1, int p2mp1) {
    P(int[] p) {
      if (p.length != 2) {
        throw new IllegalArgumentException("p[%s].length != 2".formatted(Arrays.toString(p)));
      }
      this(p[0], p[1]);
    }

    P(double p1, double p2mp1) {
      this(Numbers.toInt(p1), Numbers.toInt(p2mp1));
    }

    public P {
      if (p1 < 0 || p2mp1 < 0) {
        throw new IllegalArgumentException("p = [%d; %d] must be non-negative".formatted(p1, p2mp1));
      }
    }

    public int pSum() {
      return p1 + p2mp1;
    }

    public P add(P p) {
      return new P(p1 + p.p1, p2mp1 + p.p2mp1);
    }
  }

  sealed interface Layer3Model extends Model {
    record Relative(K k1, K k2, double hStep, P p) implements Layer3Model {
      public Relative {
        Objects.requireNonNull(k1);
        Objects.requireNonNull(k2);
        if (hStep < 0) {
          throw new IllegalArgumentException("hStep = %f must be non-negative".formatted(hStep));
        }
      }

      @Override
      public String toString() {
        return Stream.of(ModelVariable.Name.K12.of(k1.value()), ModelVariable.Name.K23.of(k2.value()),
                ModelVariable.Name.H1.of(hStep * p.p1), ModelVariable.Name.H2.of(hStep * p.pSum()))
            .map(Objects::toString).collect(Collectors.joining("; ", "Layer3{", "}"));
      }
    }
  }

  sealed interface Layer3DhModel extends Model {
    record Relative(Layer3Model.Relative relative, P dp) implements Layer3DhModel {
      public Relative {
        Objects.requireNonNull(relative);
        Objects.requireNonNull(dp);
      }

      @Override
      public String toString() {
        return Stream.of(relative,
                ModelVariable.Name.DH1.of(relative.hStep * dp.p1),
                ModelVariable.Name.DH2.of(relative.hStep * dp.pSum())
            )
            .map(Objects::toString).collect(Collectors.joining("; ", "{", "}"));
      }
    }
  }
}
