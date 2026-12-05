const REPO_URL = 'https://github.com/Dreamboat-Q/Audio-Go'

export const links = {
  repo: REPO_URL,
  releases: `${REPO_URL}/releases`,
  issues: `${REPO_URL}/issues`,
  testBuilds: `${REPO_URL}/actions/workflows/test-builds.yml`,
} as const
