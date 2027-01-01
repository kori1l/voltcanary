import { useRef } from "react";

/**
 * React keys for an editable list whose rows have no identifier of their own.
 * Call `removeKey` together with removing a row, so the other rows keep their focus and state.
 */
export function useRowKeys(rowCount: number) {
  const keys = useRef<number[]>([]);
  const nextKey = useRef(0);
  while (keys.current.length < rowCount) keys.current.push(nextKey.current++);
  keys.current.length = rowCount;
  return {
    keys: [...keys.current],
    removeKey: (index: number) => {
      keys.current.splice(index, 1);
    },
  };
}
