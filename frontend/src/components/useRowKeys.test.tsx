import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { useState } from "react";
import { afterEach, expect, it } from "vitest";
import { useRowKeys } from "./useRowKeys";

afterEach(cleanup);

function EditableList() {
  const [values, setValues] = useState(["first", "second", "third"]);
  const rows = useRowKeys(values.length);
  return (
    <>
      {values.map((value, index) => (
        <div key={rows.keys[index]}>
          <input aria-label={`Search ${value}`} />
          <button
            type="button"
            onClick={() => {
              rows.removeKey(index);
              setValues(values.filter((_, position) => position !== index));
            }}
          >
            Remove {value}
          </button>
        </div>
      ))}
      <button type="button" onClick={() => setValues([...values, "added"])}>
        Add
      </button>
    </>
  );
}

it("keeps the state of the remaining rows when a row in the middle is removed", () => {
  render(<EditableList />);
  fireEvent.change(screen.getByLabelText("Search second"), { target: { value: "typed" } });
  fireEvent.click(screen.getByRole("button", { name: "Remove first" }));
  expect(screen.getByLabelText("Search second")).toHaveValue("typed");
  expect(screen.getByLabelText("Search third")).toHaveValue("");
  fireEvent.click(screen.getByRole("button", { name: "Remove second" }));
  fireEvent.click(screen.getByRole("button", { name: "Add" }));
  expect(screen.getByLabelText("Search added")).toHaveValue("");
});
