package com.tvmonitoring.backend.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tvmonitoring.backend.service.DatabaseHealthService;
import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class HealthControllerTest {
    private static final String HEALTH_PATH = "/api/v1/health";

    private final DataSource dataSource = mock(DataSource.class, withSettings().mockMaker(MockMakers.PROXY));
    private final Connection connection = mock(Connection.class, withSettings().mockMaker(MockMakers.PROXY));
    private final MockMvc mvc = MockMvcBuilders
            .standaloneSetup(new HealthController(new DatabaseHealthService(dataSource)))
            .build();

    @Test
    void returnsUpWhenJdbcConnectionIsValid() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(true);

        mvc.perform(get(HEALTH_PATH))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"status":"UP"}
                        """, JsonCompareMode.STRICT));
        verify(connection).close();
    }

    @Test
    void returnsDownWhenJdbcConnectionIsInvalid() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(false);

        expectDown();
        verify(connection).close();
    }

    @Test
    void returnsDownWithoutDisclosingDataSourceErrors() throws Exception {
        when(dataSource.getConnection()).thenThrow(new SQLException(
                "jdbc:mysql://private.example/tvmonitoring user fixture-user password fixture-secret"));

        expectDown();
    }

    @Test
    void checksJdbcAgainAfterFailureAndReportsRecovery() throws Exception {
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenThrow(new SQLException("Validation failed")).thenReturn(true);

        expectDown();
        mvc.perform(get(HEALTH_PATH))
                .andExpect(status().isOk())
                .andExpect(content().json("""
                        {"status":"UP"}
                        """, JsonCompareMode.STRICT));
    }

    private void expectDown() throws Exception {
        mvc.perform(get(HEALTH_PATH))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"status":"DOWN"}
                        """, JsonCompareMode.STRICT));
    }
}
