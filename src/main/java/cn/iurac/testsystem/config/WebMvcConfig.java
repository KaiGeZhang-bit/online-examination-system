package cn.iurac.testsystem.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        // 1. 最高优先级，避免被覆盖
        registry.setOrder(0);
        // 2. 双重映射：classpath（编译后）+ 本地路径（原始文件），确保100%能读取到
        String classpathAvatar = "classpath:/static/avatar/";
        String localAvatar = "file:" + System.getProperty("user.dir") + "/src/main/resources/static/avatar/";
        // 3. 强制映射/avatar/**路径
        registry.addResourceHandler("/avatar/**")
                .addResourceLocations(classpathAvatar)
                .addResourceLocations(localAvatar);
    }
}