package com.aicourse.extension.support;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 扩展模块单测用的轻量 JdbcTemplate 替身：按 SQL 片段路由返回值，
 * 不连接数据库，但会真实执行 PreparedStatementCreator 以覆盖参数绑定分支。
 */
public class FakeJdbc extends JdbcTemplate {
    private final List<Rule<List<Map<String, Object>>>> lists = new ArrayList<>();
    private final List<Rule<Map<String, Object>>> maps = new ArrayList<>();
    private final List<Rule<Object>> objects = new ArrayList<>();
    private final List<Object[]> updateCalls = new ArrayList<>();
    private long nextKey = 1000L;
    private int updateResult = 1;

    public record Rule<T>(String sqlPart, Supplier<T> supplier) {
        boolean matches(String sql) {
            return sql != null && sql.contains(sqlPart);
        }
    }

    public FakeJdbc onList(String sqlPart, List<Map<String, Object>> rows) {
        lists.add(0, new Rule<>(sqlPart, () -> rows));
        return this;
    }

    public FakeJdbc onList(String sqlPart, Supplier<List<Map<String, Object>>> supplier) {
        lists.add(0, new Rule<>(sqlPart, supplier));
        return this;
    }

    public FakeJdbc onMap(String sqlPart, Map<String, Object> row) {
        maps.add(0, new Rule<>(sqlPart, () -> row));
        return this;
    }

    public FakeJdbc onMap(String sqlPart, Supplier<Map<String, Object>> supplier) {
        maps.add(0, new Rule<>(sqlPart, supplier));
        return this;
    }

    public FakeJdbc onObject(String sqlPart, Supplier<Object> supplier) {
        objects.add(0, new Rule<>(sqlPart, supplier));
        return this;
    }

    public FakeJdbc onObject(String sqlPart, Object value) {
        objects.add(0, new Rule<>(sqlPart, () -> value));
        return this;
    }

    private List<Map<String, Object>> listFor(String sql) {
        for (Rule<List<Map<String, Object>>> r : lists) if (r.matches(sql)) return r.supplier().get();
        return new ArrayList<>();
    }

    private Map<String, Object> mapFor(String sql) {
        for (Rule<Map<String, Object>> r : maps) if (r.matches(sql)) return r.supplier().get();
        return new LinkedHashMap<>();
    }

    private Object objectFor(String sql, Class<?> type) {
        for (Rule<Object> r : objects) if (r.matches(sql)) return r.supplier().get();
        if (type == Integer.class) return 0;
        if (type == Long.class) return 0L;
        if (type == Double.class) return 0.0;
        if (type == String.class) return "";
        return null;
    }

    @Override
    public List<Map<String, Object>> queryForList(String sql) {
        return listFor(sql);
    }

    @Override
    public List<Map<String, Object>> queryForList(String sql, Object... args) {
        return listFor(sql);
    }

    @Override
    public <T> List<T> queryForList(String sql, Class<T> elementType) {
        return castList(listFor(sql), elementType);
    }

    @Override
    public <T> List<T> queryForList(String sql, Class<T> elementType, Object... args) {
        return castList(listFor(sql), elementType);
    }

    @SuppressWarnings("unchecked")
    private <T> List<T> castList(List<Map<String, Object>> rows, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Object v = row.values().stream().findFirst().orElse(null);
            if (v == null || type.isInstance(v)) out.add((T) v);
            else if (type == Long.class) out.add((T) Long.valueOf(((Number) v).longValue()));
            else if (type == Integer.class) out.add((T) Integer.valueOf(((Number) v).intValue()));
            else if (type == String.class) out.add((T) String.valueOf(v));
        }
        return out;
    }

    @Override
    public Map<String, Object> queryForMap(String sql) {
        return mapFor(sql);
    }

    @Override
    public Map<String, Object> queryForMap(String sql, Object... args) {
        return mapFor(sql);
    }

    @Override
    public <T> T queryForObject(String sql, Class<T> requiredType) {
        return requiredType.cast(objectFor(sql, requiredType));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T queryForObject(String sql, Class<T> requiredType, Object... args) {
        Object value = objectFor(sql, requiredType);
        if (value == null) return null;
        if (requiredType.isInstance(value)) return requiredType.cast(value);
        if (requiredType == Integer.class && value instanceof Number n) return (T) Integer.valueOf(n.intValue());
        if (requiredType == Long.class && value instanceof Number n) return (T) Long.valueOf(n.longValue());
        if (requiredType == Double.class && value instanceof Number n) return (T) Double.valueOf(n.doubleValue());
        return requiredType.cast(value);
    }

    public FakeJdbc updateResult(int value) {
        this.updateResult = value;
        return this;
    }

    @Override
    public int update(String sql) {
        updateCalls.add(new Object[]{sql});
        return updateResult;
    }

    @Override
    public int update(String sql, Object... args) {
        updateCalls.add(new Object[]{sql, args});
        return updateResult;
    }

    @Override
    public int update(PreparedStatementCreator psc) {
        invokeCreator(psc);
        return 1;
    }

    @Override
    public int update(PreparedStatementCreator psc, KeyHolder generatedKeyHolder) {
        invokeCreator(psc);
        if (generatedKeyHolder instanceof GeneratedKeyHolder g) {
            Map<String, Object> key = new LinkedHashMap<>();
            key.put("id", nextKey++);
            g.getKeyList().add(key);
        }
        return 1;
    }

    private void invokeCreator(PreparedStatementCreator psc) {
        try {
            Connection conn = (Connection) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Connection.class},
                    (proxy, method, args) -> {
                        if (method.getName().startsWith("prepareStatement")) return fakeStatement();
                        return defaultValue(method.getReturnType());
                    });
            psc.createPreparedStatement(conn);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private PreparedStatement fakeStatement() {
        return (PreparedStatement) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{PreparedStatement.class},
                (proxy, method, args) -> defaultValue(method.getReturnType()));
    }

    private Object defaultValue(Class<?> type) {
        if (!type.isPrimitive()) return null;
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        return null;
    }

    public List<Object[]> updateCalls() {
        return updateCalls;
    }
}