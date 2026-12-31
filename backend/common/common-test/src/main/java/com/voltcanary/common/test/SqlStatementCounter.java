package com.voltcanary.common.test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;

/**
 * Counts the statements an operation sends to the database. Import it into a test context and
 * compare the count for one item with the count for many. A batch is one statement.
 */
public final class SqlStatementCounter implements BeanPostProcessor {

    private static final String EXECUTE_PREFIX = "execute";
    private static final ThreadLocal<List<String>> RECORDED = new ThreadLocal<>();

    @FunctionalInterface
    public interface Operation {
        void run() throws Exception;
    }

    /** Only statements of the calling thread count, so background jobs do not disturb the test. */
    public static List<String> statementsOf(Operation operation) throws Exception {
        List<String> statements = new ArrayList<>();
        RECORDED.set(statements);
        try {
            operation.run();
        } finally {
            RECORDED.remove();
        }
        return List.copyOf(statements);
    }

    public static DataSource counting(DataSource target) {
        return new CountingDataSource(target);
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        return bean instanceof DataSource source && !(bean instanceof CountingDataSource)
            ? counting(source)
            : bean;
    }

    private static final class CountingDataSource extends DelegatingDataSource {

        private CountingDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return observe(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return observe(super.getConnection(username, password));
        }
    }

    private static Connection observe(Connection connection) {
        return proxy(Connection.class, connection, null);
    }

    private static <T> T proxy(Class<T> type, T target, String preparedSql) {
        return type.cast(
            Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] { type },
                (self, method, arguments) -> {
                    String sql =
                        arguments != null &&
                        arguments.length > 0 &&
                        arguments[0] instanceof String text
                            ? text
                            : preparedSql;
                    if (
                        target instanceof Statement && method.getName().startsWith(EXECUTE_PREFIX)
                    ) {
                        record(sql);
                    }
                    Object result;
                    try {
                        result = method.invoke(target, arguments);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                    return result instanceof Statement statement && target instanceof Connection
                        ? statementProxy(method.getReturnType(), statement, sql)
                        : result;
                }
            )
        );
    }

    @SuppressWarnings("unchecked")
    private static Object statementProxy(Class<?> type, Statement statement, String sql) {
        return proxy((Class<Statement>) type, statement, sql);
    }

    private static void record(String sql) {
        List<String> statements = RECORDED.get();
        if (statements != null) {
            statements.add(sql == null ? "batch" : sql.strip());
        }
    }
}
