package dev.brokoli.task.processor;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class TaskNamesTest {

    @ParameterizedTest
    @CsvSource(useHeadersInDisplayName = true, textBlock = """
            Java method,        Python function,      Python name
            dailyRollup,        daily_rollup,         Daily Rollup
            score,              score,                Score
            x,                  x,                    X
            already_snake_case, already_snake_case,   Already Snake Case
            parseHTTPResponse,  parse_http_response,  Parse Http Response
            HTTPGet,            http_get,             Http Get
            loadURL,            load_url,             Load Url
            loadS3Files,        load_s3_files,        Load S3 Files
            v2Import,           v2_import,            V2 Import
            load2Db,            load2_db,             Load2 Db
            load2db,            load2db,              Load2Db
            _load__twice_,      _load__twice_,        ' Load  Twice '
            relatórioDiário,    relatório_diário,     Relatório Diário
            导入csv,             导入csv,               导入Csv
            ჩატვირთვა_დღე,      ჩატვირთვა_დღე,        ჩატვირთვა დღე
            """)
    void givesTheNameThatThePythonSdkGives(String method, String function, String name) {
        assertThat(TaskNames.displayName(method)).isEqualTo(name);
        assertThat(TaskNames.displayName(function)).isEqualTo(name);
    }
}
