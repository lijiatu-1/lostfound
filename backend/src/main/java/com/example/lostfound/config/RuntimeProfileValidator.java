package com.example.lostfound.config;

import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.PriorityOrdered;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Fail before data sources or dev runners are instantiated, not after startup. */
@Component
public class RuntimeProfileValidator implements BeanFactoryPostProcessor, EnvironmentAware, PriorityOrdered {
    static final String ERROR = "运行配置必须是单一 dev 或 prod；不能混用或使用未知 profile";
    private Environment environment;

    @Override
    public int getOrder() {
        return PriorityOrdered.HIGHEST_PRECEDENCE;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        String[] active = environment.getActiveProfiles();
        if (active.length == 0) {
            String[] defaults = environment.getDefaultProfiles();
            if (defaults.length != 1 || !"prod".equals(defaults[0])) {
                throw new IllegalStateException(ERROR);
            }
        } else if (active.length != 1 || (!"dev".equals(active[0]) && !"prod".equals(active[0]))) {
            throw new IllegalStateException(ERROR);
        }
    }
}
