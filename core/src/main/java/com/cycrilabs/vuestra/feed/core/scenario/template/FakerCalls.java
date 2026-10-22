package com.cycrilabs.vuestra.feed.core.scenario.template;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.datafaker.Faker;

/**
 * Calls Datafaker providers by name, e.g. {@code name.firstName} calls
 * {@code faker.name().firstName()}. These are the names IntelliJ uses for its
 * {@code $random.*} variables as well.
 */
final class FakerCalls {
    private record Key(Class<?> type, String name, int arguments) {
    }

    private static final Map<Key, List<Method>> METHODS = new ConcurrentHashMap<>();

    private FakerCalls() {
    }

    /**
     * @throws TemplateException
     *         if the faker has no such provider or method
     */
    static void validate(final String path, final int arguments) {
        final String[] names = path.split("\\.");
        if (names.length < 2) {
            throw new TemplateException(("Unknown function '$random.%s', faker values are written "
                    + "as $random.<provider>.<method>, e.g. $random.name.firstName").formatted(path));
        }
        Class<?> type = Faker.class;
        for (int i = 0; i < names.length - 1; i++) {
            final List<Method> providers = methods(type, names[i], 0);
            if (providers.isEmpty()) {
                throw new TemplateException("The faker has no provider '%s' in '$random.%s'"
                        .formatted(names[i], path));
            }
            type = providers.getFirst().getReturnType();
        }
        if (methods(type, names[names.length - 1], arguments).isEmpty()) {
            throw new TemplateException("The faker provider '%s' has no method '%s' with %d arguments"
                    .formatted(names[names.length - 2], names[names.length - 1], arguments));
        }
    }

    static Object call(final Faker faker, final String path, final List<Object> arguments) {
        final String[] names = path.split("\\.");
        Object target = faker;
        for (int i = 0; i < names.length - 1; i++) {
            target = invoke(target, methods(target.getClass(), names[i], 0), List.of(), path);
        }
        return invoke(target, methods(target.getClass(), names[names.length - 1],
                arguments.size()), arguments, path);
    }

    private static Object invoke(final Object target, final List<Method> candidates,
            final List<Object> arguments, final String path) {
        for (final Method method : candidates) {
            final Object[] converted = convert(arguments, method.getParameterTypes());
            if (converted == null) {
                continue;
            }
            try {
                return method.invoke(target, converted);
            } catch (final InvocationTargetException e) {
                throw new TemplateException("$random.%s failed: %s".formatted(path,
                        e.getCause().getMessage()), e.getCause());
            } catch (final IllegalAccessException e) {
                throw new TemplateException("$random.%s is not accessible".formatted(path), e);
            }
        }
        throw new TemplateException("$random.%s cannot be called with %s".formatted(path,
                arguments.stream().map(Values::text).toList()));
    }

    private static Object[] convert(final List<Object> arguments, final Class<?>[] types) {
        final Object[] converted = new Object[types.length];
        for (int i = 0; i < types.length; i++) {
            try {
                converted[i] = convert(arguments.get(i), types[i]);
            } catch (final RuntimeException e) {
                return null;
            }
            if (converted[i] == null && types[i].isPrimitive()) {
                return null;
            }
        }
        return converted;
    }

    private static Object convert(final Object value, final Class<?> type) {
        if (type == String.class) {
            return Values.text(value);
        }
        if (type == int.class || type == Integer.class) {
            return Values.number(value).intValueExact();
        }
        if (type == long.class || type == Long.class) {
            return Values.number(value).longValueExact();
        }
        if (type == double.class || type == Double.class) {
            return Values.number(value).doubleValue();
        }
        if (type == float.class || type == Float.class) {
            return Values.number(value).floatValue();
        }
        if (type == BigDecimal.class) {
            return Values.number(value);
        }
        if (type == boolean.class || type == Boolean.class) {
            if (value instanceof final Boolean bool) {
                return bool;
            }
            throw new IllegalArgumentException("not a boolean");
        }
        if (type.isInstance(value)) {
            return value;
        }
        throw new IllegalArgumentException("cannot convert to " + type.getName());
    }

    private static List<Method> methods(final Class<?> type, final String name,
            final int arguments) {
        return METHODS.computeIfAbsent(new Key(type, name, arguments),
                key -> Arrays.stream(key.type().getMethods())
                        .filter(method -> method.getName().equals(key.name())
                                && method.getParameterCount() == key.arguments()
                                && !Modifier.isStatic(method.getModifiers())
                                && method.getReturnType() != void.class)
                        .toList());
    }
}
