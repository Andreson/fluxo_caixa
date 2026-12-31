package br.com.fluxocaixa.reports.infrastructure.mongo.config;

import com.mongodb.ReadConcern;
import com.mongodb.TransactionOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;

@Configuration
class MongoConfig {

    @Bean
    MongoTransactionManager transactionManager(MongoDatabaseFactory fabrica) {
        return new MongoTransactionManager(
                fabrica, TransactionOptions.builder().readConcern(ReadConcern.SNAPSHOT).build());
    }
}
