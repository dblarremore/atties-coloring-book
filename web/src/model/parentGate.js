/**
 * Generates a randomized larger-number challenge using two distinct two-digit numbers (10..99).
 */
export function createParentChallenge(randomFn = Math.random) {
  const pickTwoDigit = () => 10 + Math.floor(randomFn() * 90);
  const first = Math.min(99, Math.max(10, pickTwoDigit()));
  let second = Math.min(99, Math.max(10, pickTwoDigit()));
  let guard = 0;
  while (second === first && guard < 20) {
    second = Math.min(99, Math.max(10, pickTwoDigit()));
    guard += 1;
  }
  if (second === first) {
    second = first === 99 ? 10 : first + 1;
  }
  const largerNumber = Math.max(first, second);
  return {
    first,
    second,
    largerNumber,
    accepts(answer) {
      return Number(answer) === largerNumber;
    },
  };
}
