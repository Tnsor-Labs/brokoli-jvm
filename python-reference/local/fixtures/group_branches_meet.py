from brokoli import Map, Pipeline, code, group, source_db
from brokoli.ir import ir_digest, render_ir
from brokoli.nodes import condition_node, contract_gate

SAME_ROWS = "output_data = rows"

with Pipeline("Order checks", pipeline_id="order-checks") as p:
    orders = source_db("Orders", query="SELECT shop, total FROM orders", conn_id="shop")
    with group("Per shop", map=Map(over=orders, key="shop")):
        big = condition_node("Big", input=code("First", script=SAME_ROWS), expression="row_count > 0")
        left = code("Left", script=SAME_ROWS)
        right = code("Right", script=SAME_ROWS)
        big.when(left)
        big.otherwise(right)
        check = contract_gate(
            "Check",
            contract={
                "ir_version": "1.0",
                "contract": {"id": "orders", "version": "1"},
                "input": {"kind": "record-stream"},
                "rules": [
                    {
                        "id": "unique-shop",
                        "kind": "stream",
                        "path": "$.shop",
                        "predicate": {"op": "unique"},
                        "on_breach": {"action": "reject"},
                    }
                ],
            },
        )
        left >> check
        right >> check

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
