package app.cricket;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;

@Configuration
class DatabaseConfiguration {
    @Bean
    InitializingBean verifyDatabase(MongoTemplate mongo) {
        return () -> {
            var hello = mongo.executeCommand("{ hello: 1 }");
            if (!hello.getBoolean("isWritablePrimary", false) || !hello.containsKey("setName")) {
                throw new IllegalStateException("A writable MongoDB replica set is required");
            }
        };
    }
}
