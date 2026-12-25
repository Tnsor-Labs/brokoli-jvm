from brokoli import Pipeline, apply_pipelines, source_file
from brokoli.ir import ir_digest, render_ir


with Pipeline("Shop loads", pipeline_id="shops") as pipeline:
    rows = source_file("Definitions", path="/data/pipelines.json", format="json")
    apply_pipelines(
        "Apply",
        rows,
        apply="auto",
        max_pipelines=200,
        max_nodes=20,
        allow_empty=False,
        run_on_input_change=True,
    )


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
