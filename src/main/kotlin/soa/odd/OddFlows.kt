package soa.odd

import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.integration.dsl.IntegrationFlow
import org.springframework.integration.dsl.integrationFlow
import soa.numbers.NumberData

private val logger = LoggerFactory.getLogger("soa.Lab5")

@Configuration
class OddFlows {
    /** Translates NumberData to OddNumberData and handles it. */
    @Bean
    fun oddFlow(): IntegrationFlow =
        integrationFlow("oddChannel") {
            transform { m: NumberData ->
                val odd = OddNumberData(m.data)
                logger.info("  ⚙️  Odd Transformer: {} → {}", m, odd)
                odd
            }
            handle<OddNumberData> { odd, _ ->
                logger.info("  ✅ Odd Handler: Processed [{}]", odd)
            }
        }
}
