package com.dawnrise.academic.config;

import com.dawnrise.academic.security.AuthenticatedAcademicActor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.transaction.TransactionExecution;
import org.springframework.transaction.TransactionExecutionListener;

/** Tells the database who is acting, so a removed record always names the person who removed it. */
@Configuration
public class TransactionActorConfig {

    @Bean
    TransactionExecutionListener transactionActorListener(ObjectProvider<JdbcClient> jdbc) {
        return new TransactionExecutionListener() {
            @Override
            public void afterBegin(TransactionExecution transaction, Throwable beginFailure) {
                if (beginFailure != null || transaction.isReadOnly()
                        || !(SecurityContextHolder.getContext().getAuthentication()
                        instanceof JwtAuthenticationToken authentication)) {
                    return;
                }
                jdbc.getObject().sql("SELECT set_config('dawnrise.actor_user_id', :actor, TRUE)")
                        .param("actor", Long.toString(AuthenticatedAcademicActor.userId(authentication)))
                        .query(String.class).single();
            }
        };
    }
}
