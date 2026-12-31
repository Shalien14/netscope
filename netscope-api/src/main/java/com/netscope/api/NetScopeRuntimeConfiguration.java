package com.netscope.api;

import com.netscope.discovery.NetScopeRuntime;
import com.netscope.discovery.NetScopeRuntimeFactory;
import com.netscope.discovery.NetScopeRuntimeManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.sql.SQLException;

/** Owns one shared NetScope service graph for the lifetime of the web application context. */
@Configuration(proxyBeanMethods = false)
public class NetScopeRuntimeConfiguration {
    @Bean(destroyMethod = "close")
    @ConditionalOnMissingBean(NetScopeRuntime.class)
    NetScopeRuntime netScopeRuntime() throws IOException, SQLException {
        return new NetScopeRuntimeManager(NetScopeRuntimeFactory.start());
    }
}
