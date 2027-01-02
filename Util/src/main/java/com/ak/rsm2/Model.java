package com.ak.rsm2;

import com.ak.math.ModelVariable;
import com.ak.util.Numbers;

import java.util.Arrays;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public sealed interface Model extends Mergeable<Model>, Roundable<Model> {
  @Override
  default Model merge(Model model) {
    throw new UnsupportedOperationException(model.toString());
  }

  @Override
  default Model round() {
    return this;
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
      public Model round() {
        return new Relative(k.round(), Numbers.round(h, 6));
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
      public Model round() {
        return new Relative((Layer2Model.Relative) relative.round(), Numbers.round(dh, 6));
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
    String LAYER_3_PREFIX = "Layer3{";

    record Relative(K k1, K k2, double hStep, P p) implements Layer3Model {
      public Relative {
        Objects.requireNonNull(k1);
        Objects.requireNonNull(k2);
        if (hStep < 0) {
          throw new IllegalArgumentException("hStep = %f must be non-negative".formatted(hStep));
        }
      }

      @Override
      public Model round() {
        return new Relative(k1.round(), k2.round(), hStep, p);
      }

      @Override
      public String toString() {
        return Stream.of(ModelVariable.Name.K12.of(k1.value()), ModelVariable.Name.K23.of(k2.value()),
                ModelVariable.Name.H1.of(hStep * p.p1), ModelVariable.Name.H2.of(hStep * p.pSum()))
            .map(Objects::toString).collect(Collectors.joining("; ", LAYER_3_PREFIX, "}"));
      }
    }

    record Absolute(ModelParam.Rho1 rho1, ModelParam.Rho2 rho2, ModelParam.Rho3 rho3,
                    ModelParam.H1 h1, ModelParam.H2 h2) implements Model {
      public Absolute {
        Objects.requireNonNull(rho1);
        Objects.requireNonNull(rho2);
        Objects.requireNonNull(rho3);
        Objects.requireNonNull(h1);
        Objects.requireNonNull(h2);
      }

      @Override
      public String toString() {
        return Stream.of(rho1, rho2, rho3, h1, h2).map(Objects::toString)
            .collect(Collectors.joining("; ", LAYER_3_PREFIX, "}"));
      }

      @Override
      public Model merge(Model model) {
        if (model instanceof Layer3Model.Absolute(
            ModelParam.Rho1 thatRho1, ModelParam.Rho2 thatRho2, ModelParam.Rho3 thatRho3,
            ModelParam.H1 thatH1, ModelParam.H2 thatH2
        )) {
          return new Layer3Model.Absolute(rho1.merge(thatRho1), rho2.merge(thatRho2), rho3.merge(thatRho3), h1.merge(thatH1), h2.merge(thatH2));
        }
        else {
          return Model.super.merge(model);
        }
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
      public Model round() {
        return new Relative((Layer3Model.Relative) relative.round(), dp);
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

    record Absolute(Layer3Model.Absolute absolute, ModelParam.DH1 dh1, ModelParam.DH2 dh2) implements Model {
      public Absolute {
        Objects.requireNonNull(absolute);
        Objects.requireNonNull(dh1);
        Objects.requireNonNull(dh2);
      }

      @Override
      public String toString() {
        return Stream.of(absolute, dh1, dh2).map(Objects::toString).collect(Collectors.joining("; ", "{", "}"));
      }

      @Override
      public Model merge(Model model) {
        if (model instanceof Layer3DhModel.Absolute(
            Layer3Model.Absolute thatAbsolute, ModelParam.DH1 thatDh1, ModelParam.DH2 thatDh2
        )) {
          return new Layer3DhModel.Absolute(
              new Layer3Model.Absolute(
                  absolute.rho1.merge(thatAbsolute.rho1), absolute.rho2.merge(thatAbsolute.rho2), absolute.rho3.merge(thatAbsolute.rho3),
                  absolute.h1.merge(thatAbsolute.h1), absolute.h2.merge(thatAbsolute.h2)
              ),
              dh1.merge(thatDh1), dh2.merge(thatDh2));
        }
        else {
          return Model.super.merge(model);
        }
      }
    }
  }
}
