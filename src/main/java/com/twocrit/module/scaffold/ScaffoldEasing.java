package com.twocrit.module.scaffold;

/**
 * The easing functions Coolware exposes on Scaffold's Telly rotation.
 * Kept as names rather than an enum so the config stores the same readable value the menu shows.
 */
public final class ScaffoldEasing {

    private ScaffoldEasing() {
    }

    public static double ease(String name, double x) {
        if (x <= 0.0D) return 0.0D;
        if (x >= 1.0D) return 1.0D;
        if (name == null) return x;

        switch (name) {
            case ScaffoldSettings.EASING_IN_SINE:
                return 1.0D - Math.cos(x * Math.PI / 2.0D);
            case ScaffoldSettings.EASING_OUT_SINE:
                return Math.sin(x * Math.PI / 2.0D);
            case ScaffoldSettings.EASING_IN_OUT_SINE:
                return -(Math.cos(Math.PI * x) - 1.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_QUAD:
                return x * x;
            case ScaffoldSettings.EASING_OUT_QUAD:
                return 1.0D - (1.0D - x) * (1.0D - x);
            case ScaffoldSettings.EASING_IN_OUT_QUAD:
                return x < 0.5D ? 2.0D * x * x
                        : 1.0D - Math.pow(-2.0D * x + 2.0D, 2.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_CUBIC:
                return x * x * x;
            case ScaffoldSettings.EASING_OUT_CUBIC:
                return 1.0D - Math.pow(1.0D - x, 3.0D);
            case ScaffoldSettings.EASING_IN_OUT_CUBIC:
                return x < 0.5D ? 4.0D * x * x * x
                        : 1.0D - Math.pow(-2.0D * x + 2.0D, 3.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_QUART:
                return x * x * x * x;
            case ScaffoldSettings.EASING_OUT_QUART:
                return 1.0D - Math.pow(1.0D - x, 4.0D);
            case ScaffoldSettings.EASING_IN_OUT_QUART:
                return x < 0.5D ? 8.0D * x * x * x * x
                        : 1.0D - Math.pow(-2.0D * x + 2.0D, 4.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_QUINT:
                return x * x * x * x * x;
            case ScaffoldSettings.EASING_OUT_QUINT:
                return 1.0D - Math.pow(1.0D - x, 5.0D);
            case ScaffoldSettings.EASING_IN_OUT_QUINT:
                return x < 0.5D ? 16.0D * x * x * x * x * x
                        : 1.0D - Math.pow(-2.0D * x + 2.0D, 5.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_EXPO:
                return Math.pow(2.0D, 10.0D * x - 10.0D);
            case ScaffoldSettings.EASING_OUT_EXPO:
                return 1.0D - Math.pow(2.0D, -10.0D * x);
            case ScaffoldSettings.EASING_IN_OUT_EXPO:
                return x < 0.5D ? Math.pow(2.0D, 20.0D * x - 10.0D) / 2.0D
                        : (2.0D - Math.pow(2.0D, -20.0D * x + 10.0D)) / 2.0D;
            case ScaffoldSettings.EASING_IN_CIRC:
                return 1.0D - Math.sqrt(1.0D - Math.pow(x, 2.0D));
            case ScaffoldSettings.EASING_OUT_CIRC:
                return Math.sqrt(1.0D - Math.pow(x - 1.0D, 2.0D));
            case ScaffoldSettings.EASING_IN_OUT_CIRC:
                return x < 0.5D
                        ? (1.0D - Math.sqrt(1.0D - Math.pow(2.0D * x, 2.0D))) / 2.0D
                        : (Math.sqrt(1.0D - Math.pow(-2.0D * x + 2.0D, 2.0D)) + 1.0D) / 2.0D;
            case ScaffoldSettings.EASING_IN_BACK:
                return backIn(x);
            case ScaffoldSettings.EASING_OUT_BACK:
                return backOut(x);
            case ScaffoldSettings.EASING_IN_OUT_BACK:
                return backInOut(x);
            case ScaffoldSettings.EASING_IN_ELASTIC:
                return elasticIn(x);
            case ScaffoldSettings.EASING_OUT_ELASTIC:
                return elasticOut(x);
            case ScaffoldSettings.EASING_IN_OUT_ELASTIC:
                return elasticInOut(x);
            case ScaffoldSettings.EASING_IN_BOUNCE:
                return 1.0D - bounceOut(1.0D - x);
            case ScaffoldSettings.EASING_OUT_BOUNCE:
                return bounceOut(x);
            case ScaffoldSettings.EASING_IN_OUT_BOUNCE:
                return x < 0.5D ? (1.0D - bounceOut(1.0D - 2.0D * x)) / 2.0D
                        : (1.0D + bounceOut(2.0D * x - 1.0D)) / 2.0D;
            default:
                return x;
        }
    }

    private static double backIn(double x) {
        double c1 = 1.70158D;
        double c3 = c1 + 1.0D;
        return c3 * x * x * x - c1 * x * x;
    }

    private static double backOut(double x) {
        double c1 = 1.70158D;
        double c3 = c1 + 1.0D;
        return 1.0D + c3 * Math.pow(x - 1.0D, 3.0D) + c1 * Math.pow(x - 1.0D, 2.0D);
    }

    private static double backInOut(double x) {
        double c1 = 1.70158D;
        double c2 = c1 * 1.525D;
        return x < 0.5D
                ? (Math.pow(2.0D * x, 2.0D) * ((c2 + 1.0D) * 2.0D * x - c2)) / 2.0D
                : (Math.pow(2.0D * x - 2.0D, 2.0D)
                * ((c2 + 1.0D) * (x * 2.0D - 2.0D) + c2) + 2.0D) / 2.0D;
    }

    private static double elasticIn(double x) {
        double c4 = 2.0D * Math.PI / 3.0D;
        return -Math.pow(2.0D, 10.0D * x - 10.0D) * Math.sin((x * 10.0D - 10.75D) * c4);
    }

    private static double elasticOut(double x) {
        double c4 = 2.0D * Math.PI / 3.0D;
        return Math.pow(2.0D, -10.0D * x) * Math.sin((x * 10.0D - 0.75D) * c4) + 1.0D;
    }

    private static double elasticInOut(double x) {
        double c5 = 2.0D * Math.PI / 4.5D;
        return x < 0.5D
                ? -(Math.pow(2.0D, 20.0D * x - 10.0D)
                * Math.sin((20.0D * x - 11.125D) * c5)) / 2.0D
                : (Math.pow(2.0D, -20.0D * x + 10.0D)
                * Math.sin((20.0D * x - 11.125D) * c5)) / 2.0D + 1.0D;
    }

    private static double bounceOut(double x) {
        double n1 = 7.5625D;
        double d1 = 2.75D;
        if (x < 1.0D / d1) return n1 * x * x;
        if (x < 2.0D / d1) {
            x -= 1.5D / d1;
            return n1 * x * x + 0.75D;
        }
        if (x < 2.5D / d1) {
            x -= 2.25D / d1;
            return n1 * x * x + 0.9375D;
        }
        x -= 2.625D / d1;
        return n1 * x * x + 0.984375D;
    }
}
