package exotic.app.planta.service.agentassistant.excel.adapter;

import exotic.app.planta.service.agentassistant.excel.AssistantExcelPort;
import exotic.app.planta.service.agentassistant.excel.AssistantExcelService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Host assembly; the Excel core itself has no Spring dependency. */
@Configuration
public class AssistantExcelConfiguration {
    @Bean(destroyMethod = "close")
    AssistantExcelService assistantExcelService(AssistantExcelPort spreadsheets) {
        return new AssistantExcelService(spreadsheets);
    }
}
