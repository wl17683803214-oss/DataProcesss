package com.example.dataadmin.mapper;

import com.example.dataadmin.dto.collection.InterfaceQueryRequest;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.MutablePropertyValues;
import org.springframework.format.support.DefaultFormattingConversionService;
import org.springframework.web.bind.WebDataBinder;

import javax.validation.Validation;
import javax.validation.ValidatorFactory;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class CollectInterfaceMultiFilterTest {
    @Test
    void bindsAndFiltersBothPageAndCount() throws Exception {
        InterfaceQueryRequest request = new InterfaceQueryRequest();
        WebDataBinder binder = new WebDataBinder(request);
        binder.setConversionService(new DefaultFormattingConversionService());
        binder.bind(new MutablePropertyValues(Collections.singletonMap("rpcEnabledList", "0,2")));
        assertFalse(binder.getBindingResult().hasErrors());
        assertEquals(Arrays.asList(0, 2), request.getRpcEnabledList());
        request.setRpcEnabled(1);
        Configuration configuration = new Configuration();
        String resource = "mapper/CollectInterfaceConfigMapper.xml";
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input);
            new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
        }
        for (String statement : Arrays.asList("findPage", "count")) {
            String sql = configuration.getMappedStatement("com.example.dataadmin.mapper.CollectInterfaceConfigMapper." + statement)
                    .getBoundSql(request).getSql().replaceAll("\\s+", " ");
            assertTrue(sql.contains("coalesce(rpc_enabled, 0) in"));
            assertFalse(sql.contains("coalesce(rpc_enabled, 0) ="));
        }
        request.setRpcEnabledList(Collections.emptyList());
        assertTrue(configuration.getMappedStatement("com.example.dataadmin.mapper.CollectInterfaceConfigMapper.count")
                .getBoundSql(request).getSql().contains("coalesce(rpc_enabled, 0) ="));
        request.setRpcEnabledList(Arrays.asList(0, 3));
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            assertFalse(factory.getValidator().validate(request).isEmpty());
        }

        InterfaceQueryRequest exclusion = new InterfaceQueryRequest();
        WebDataBinder exclusionBinder = new WebDataBinder(exclusion);
        exclusionBinder.setConversionService(new DefaultFormattingConversionService());
        exclusionBinder.bind(new MutablePropertyValues(Collections.singletonMap("excludeRpcEnabled", "1")));
        assertFalse(exclusionBinder.getBindingResult().hasErrors());
        assertEquals(Integer.valueOf(1), exclusion.getExcludeRpcEnabled());
        for (String statement : Arrays.asList("findPage", "count")) {
            String sql = configuration.getMappedStatement("com.example.dataadmin.mapper.CollectInterfaceConfigMapper." + statement)
                    .getBoundSql(exclusion).getSql().replaceAll("\\s+", " ");
            assertTrue(sql.contains("coalesce(rpc_enabled, 0) <> ?"));
            assertFalse(sql.contains("coalesce(rpc_enabled, 0) in"));
            assertFalse(sql.contains("coalesce(rpc_enabled, 0) ="));
        }
    }
}
