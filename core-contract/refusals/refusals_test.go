package engine

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/Tnsor-Labs/brokoli/extensions"
	"github.com/Tnsor-Labs/brokoli/models"
	"github.com/Tnsor-Labs/brokoli/pkg/common"
	"github.com/Tnsor-Labs/brokoli/pkg/fetchers"
	"github.com/Tnsor-Labs/brokoli/pkg/netguard"
)

type jvmRefusal struct {
	Name     string          `json:"name"`
	Core     string          `json:"core"`
	Accepted json.RawMessage `json:"accepted"`
	Refused  json.RawMessage `json:"refused"`
}

var jvmFixturesRefusedByCore = map[string]bool{
	"wait_contract":       true,
	"migrate_dbt_options": true,
}

var jvmFixturesThatNeedNode = map[string]bool{
	"io_options": true,
}

const jvmAction = "acme_refresh"

type jvmInstalledPlugin map[string]bool

var jvmFixturesPlugin = jvmInstalledPlugin{
	"source_acme": true,
	"acme_events": true,
	"acme_clean":  true,
	"sink_acme":   true,
	jvmAction:     true,
}

func (jvmInstalledPlugin) Name() string { return "acme" }

func (plugin jvmInstalledPlugin) CanHandle(nodeType string) bool { return plugin[nodeType] }

func (jvmInstalledPlugin) DeclaredCapabilities(nodeType string) ([]string, bool) {
	return []string{models.CapabilityCompute, models.CapabilityAction}, nodeType == jvmAction
}

func (jvmInstalledPlugin) Execute(extensions.ExecutionContext) (*extensions.ExecutionResult, error) {
	return nil, errors.New("the plugin of the fixtures only validates")
}

func TestJvmBuilderAndCoreRefuseTheSamePipelines(t *testing.T) {
	var refusals []jvmRefusal
	readJvmJSON(t, os.Getenv("BROKOLI_JVM_REFUSALS"), &refusals)
	if len(refusals) == 0 {
		t.Fatal("no case to check")
	}
	for _, refusal := range refusals {
		t.Run(refusal.Name, func(t *testing.T) {
			accepted := jvmPipeline(t, refusal.Accepted)
			if problems := validationErrors(accepted); len(problems) > 0 {
				t.Errorf("core refuses a pipeline the JVM builder writes: %s", strings.Join(problems, "; "))
			}
			if refusal.Core != "ValidatePipeline" {
				if problems := jvmCoreRefusal(t, refusal.Core, accepted); len(problems) > 0 {
					t.Errorf("%s refuses a pipeline the JVM builder writes: %s", refusal.Core, strings.Join(problems, "; "))
				}
			}
			if problems := jvmCoreRefusal(t, refusal.Core, jvmPipeline(t, refusal.Refused)); len(problems) == 0 {
				t.Errorf("%s accepts a pipeline the JVM builder refuses", refusal.Core)
			}
		})
	}
}

func TestCoreAcceptsTheJvmBuildersFixtures(t *testing.T) {
	reference := os.Getenv("BROKOLI_JVM_REFERENCE")
	for _, pattern := range []string{"expected/*.ir.json", "local/expected/*.ir.json"} {
		paths, err := filepath.Glob(filepath.Join(reference, pattern))
		if err != nil || len(paths) == 0 {
			t.Fatalf("no fixture at %s in %s: %v", pattern, reference, err)
		}
		for _, path := range paths {
			name := strings.TrimSuffix(filepath.Base(path), ".ir.json")
			t.Run(name, func(t *testing.T) {
				if jvmFixturesThatNeedNode[name] {
					t.Skip("core looks for the Node executable the fixture names on this machine")
				}
				var pipeline models.Pipeline
				readJvmJSON(t, path, &pipeline)
				problems := validationErrors(pipeline)
				if jvmFixturesRefusedByCore[name] && len(problems) == 0 {
					t.Error("core accepts a fixture whose edges the JVM builder refuses")
				}
				if !jvmFixturesRefusedByCore[name] && len(problems) > 0 {
					t.Errorf("core refuses a pipeline the JVM builder writes: %s", strings.Join(problems, "; "))
				}
			})
		}
	}
}

func readJvmJSON(t *testing.T, path string, target any) {
	t.Helper()
	content, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal(content, target); err != nil {
		t.Fatalf("%s: %v", path, err)
	}
}

func jvmPipeline(t *testing.T, ir json.RawMessage) models.Pipeline {
	t.Helper()
	var pipeline models.Pipeline
	if err := json.Unmarshal(ir, &pipeline); err != nil {
		t.Fatal(err)
	}
	return pipeline
}

func validationErrors(pipeline models.Pipeline) []string {
	return ValidatePipeline(&pipeline, jvmFixturesPlugin).Errors
}

func jvmCoreRefusal(t *testing.T, core string, pipeline models.Pipeline) []string {
	t.Helper()
	switch core {
	case "ValidatePipeline":
		return validationErrors(pipeline)
	case "Pipeline.Validate":
		pipeline.ID = pipeline.PipelineID
		return jvmErrors(pipeline.Validate())
	case "RefuseUnearnedWrite":
		config := jvmNode(t, pipeline, models.NodeTypeMigrate).Config
		return jvmErrors(RefuseUnearnedWrite(getStr(config, "dest_uri"), getStr(config, "mode")))
	case "GenerateSQL":
		return jvmErrors(writeJvmRow(t, pipeline))
	case "uploadPartSize":
		_, err := uploadPartSize(jvmNode(t, pipeline, models.NodeTypeSinkFile))
		return jvmErrors(err)
	case "parseWaitCondition":
		_, _, _, err := parseWaitCondition(jvmNode(t, pipeline, models.NodeTypeWait))
		return jvmErrors(err)
	case "bindSQLParams":
		return bindJvmQuery(t, getStr(jvmNode(t, pipeline, models.NodeTypeSourceDB).Config, "query"))
	case "FetchPaginatedResumable":
		return jvmErrors(fetchJvmPages(t, jvmNode(t, pipeline, models.NodeTypeSourceAPI)))
	case "runSourceAPI":
		return jvmErrors(runJvmSourceAPI(t, jvmNode(t, pipeline, models.NodeTypeSourceAPI)))
	}
	t.Fatalf("no core function %q to check a case with", core)
	return nil
}

func jvmNode(t *testing.T, pipeline models.Pipeline, nodeType models.NodeType) models.Node {
	t.Helper()
	for _, node := range pipeline.Nodes {
		if node.Type == nodeType {
			return node
		}
	}
	t.Fatalf("no %s node", nodeType)
	return models.Node{}
}

func writeJvmRow(t *testing.T, pipeline models.Pipeline) error {
	t.Helper()
	write := jvmWrite(t, pipeline)
	if canBulkWrite(write) {
		return nil
	}
	_, err := GenerateSQL(write, &common.DataSet{Columns: []string{"id"}, Rows: []common.DataRow{{"id": 1}}})
	return err
}

func jvmWrite(t *testing.T, pipeline models.Pipeline) SQLGenConfig {
	t.Helper()
	for _, node := range pipeline.Nodes {
		if node.Type == models.NodeTypeMigrate {
			migration, err := (&Runner{}).newMigration(node)
			if err != nil {
				t.Fatal(err)
			}
			return migration.write
		}
	}
	_, write := sinkWriteConfig(jvmNode(t, pipeline, models.NodeTypeSinkDB))
	return write
}

func jvmErrors(err error) []string {
	if err == nil {
		return nil
	}
	return []string{err.Error()}
}

func bindJvmQuery(t *testing.T, query string) []string {
	t.Helper()
	databases := []string{"postgres://db", "mysql://db", "sqlite://db", "sqlserver://db", "oracle://db", "clickhouse://db", "bigquery://db"}
	var problems []string
	for _, uri := range databases {
		_, _, err := bindSQLParams(query, sqlParamDialectFor(uri), func(string) string { return "0" })
		problems = append(problems, jvmErrors(err)...)
	}
	if len(problems) > 0 && len(problems) < len(databases) {
		t.Fatalf("core binds %q on some databases only: %s", query, strings.Join(problems, "; "))
	}
	return problems
}

func fetchJvmPages(t *testing.T, node models.Node) error {
	t.Helper()
	_, err := (&fetchers.RESTFetcher{}).FetchPaginatedResumable(jvmEndpoint(t), node.Config, nil, nil, nil)
	return err
}

func runJvmSourceAPI(t *testing.T, node models.Node) error {
	t.Helper()
	t.Cleanup(netguard.SetOutboundForTesting(netguard.Policy{AllowLoopback: true}))
	node.Config["url"] = jvmEndpoint(t)
	runner := &Runner{
		run:             &models.Run{ID: "run"},
		checkpointStore: NewLocalDiskPaginationCheckpointStore(t.TempDir()),
	}
	_, err := runner.runSourceAPI(context.Background(), node)
	return err
}

func jvmEndpoint(t *testing.T) string {
	t.Helper()
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte("[]"))
	}))
	t.Cleanup(server.Close)
	return server.URL
}
