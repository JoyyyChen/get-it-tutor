package com.joychen.getittutor.config;

import org.apache.ibatis.type.BaseTypeHandler;
import org.apache.ibatis.type.JdbcType;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class JsonbStringTypeHandler extends BaseTypeHandler<String> {

    @Override
    public void setNonNullParameter(PreparedStatement ps, int i, String parameter, JdbcType jdbcType)
            throws SQLException {
        String dbProduct = ps.getConnection().getMetaData().getDatabaseProductName();
        if (dbProduct != null && dbProduct.toLowerCase().contains("postgres")) {
            try {
                Class<?> pgObjectClass = Class.forName("org.postgresql.util.PGobject");
                Object pgObject = pgObjectClass.getDeclaredConstructor().newInstance();
                pgObjectClass.getMethod("setType", String.class).invoke(pgObject, "jsonb");
                pgObjectClass.getMethod("setValue", String.class).invoke(pgObject, parameter);
                ps.setObject(i, pgObject);
            } catch (Exception ex) {
                throw new SQLException("Failed to bind JSONB parameter", ex);
            }
        } else {
            ps.setBytes(i, parameter.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    @Override
    public String getNullableResult(ResultSet rs, String columnName) throws SQLException {
        return rs.getString(columnName);
    }

    @Override
    public String getNullableResult(ResultSet rs, int columnIndex) throws SQLException {
        return rs.getString(columnIndex);
    }

    @Override
    public String getNullableResult(CallableStatement cs, int columnIndex) throws SQLException {
        return cs.getString(columnIndex);
    }
}
