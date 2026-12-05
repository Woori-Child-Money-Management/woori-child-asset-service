import { initialState, type State } from './model';

/** Discard the local demo run while retaining deliberately saved letters. */
export function resetLocalDemoSession(previous: State): State {
  return { ...structuredClone(initialState), capsuleNotes: structuredClone(previous.capsuleNotes) };
}
