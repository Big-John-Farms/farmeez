/** Walk a list endpoint in limit/offset pages until the server returns a short page. */
export async function fetchAllPages<T>(
  fetchPage: (offset: number, limit: number) => Promise<T[]>,
  pageSize = 1000,
): Promise<T[]> {
  const out: T[] = [];
  for (let offset = 0; ; offset += pageSize) {
    const page = await fetchPage(offset, pageSize);
    out.push(...page);
    if (page.length < pageSize) return out;
  }
}
