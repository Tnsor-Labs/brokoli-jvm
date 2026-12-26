from brokoli import Map, Pipeline, code, group, source_db
from brokoli.ir import ir_digest, render_ir
from brokoli.nodes import condition_node, union

SAME_ROWS = "output_data = rows"

with Pipeline("Order checks", pipeline_id="order-checks") as p:
    orders = source_db("Orders", query="SELECT shop, total FROM orders", conn_id="shop")
    with group("Per shop", map=Map(over=orders, key="shop")):
        big = condition_node("Big", expression="row_count > 0")
        left = code("Left", script=SAME_ROWS)
        right = code("Right", script=SAME_ROWS)
        big.when(left)
        big.otherwise(right)
        union("Both", left, right)

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
