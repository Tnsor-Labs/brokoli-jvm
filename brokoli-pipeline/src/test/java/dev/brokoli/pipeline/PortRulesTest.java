package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortRulesTest {

    private static final String TASK_CLASS = PortRulesTest.class.getName();
    private static final String ROWS = """
            {"value":{"kind":"dataset","row":{"kind":"unknown"}}}""";
    private static final String TASK_FILE = """
            {"format":"brokoli.jvm-tasks/v1","class":"%1$s","tasks":[\
            {"method":"split","entrypoint":"%1$s_BrokoliTasks#split","name":"Split","effects":"pure","interface":\
            {"contract":"brokoli.task-interface/v1","inputs":{"input":%2$s},"outputs":{"refunds":%2$s,"orders":%2$s}},\
            "parameters":null},\
            {"method":"report","entrypoint":"%1$s_BrokoliTasks#report","name":"Report","effects":"pure","interface":\
            {"contract":"brokoli.task-interface/v1","inputs":{"paid":%2$s,"returned":%2$s},"outputs":{"result":%2$s}},\
            "parameters":null}]}
            """.formatted(TASK_CLASS, ROWS);

    @TempDir
    Path folder;

    @Test
    void refusesATaskWithNamedInputsOrOutputsAndLeavesThePipelineAsItWas() throws IOException {
        write("META-INF/brokoli/tasks/" + TASK_CLASS + ".json", TASK_FILE);
        write(TASK_CLASS.replace('.', '/') + ".class", "class");
        write(TASK_CLASS.replace('.', '/') + "_BrokoliTasks.class", "entry");
        Pipeline p = Pipeline.builder("Payments").project(TaskProject.of(folder, List.of())).build();
        DatasetRef payments = p.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
        String before = p.toJson();

        assertThatThrownBy(() -> p.task(PortRulesTest.class, "split", payments))
                .isInstanceOf(PipelineException.class)
                .hasMessage("task Split has the inputs input and the outputs orders, refunds, and the pipeline builder"
                        + " cannot connect named inputs and outputs yet");
        assertThatThrownBy(() -> p.task(PortRulesTest.class, "report", payments))
                .isInstanceOf(PipelineException.class)
                .hasMessage("task Report has the inputs paid, returned and the outputs result, and the pipeline"
                        + " builder cannot connect named inputs and outputs yet");
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.taskBundles()).isEmpty();
    }

    private void write(String path, String body) throws IOException {
        Path file = folder.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, body);
    }
}
