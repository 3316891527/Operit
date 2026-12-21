'use strict';

const ThemeDevInstallerState = { logs: [], stagingRoot: null };

const ThemeDevInstaller = (function () {
  const SKILL_NAME = 'Operit_Theme_DEV';
  const OPERIT_ROOT = '/sdcard/Download/Operit';
  const SKILL_ROOT = `${OPERIT_ROOT}/skills/${SKILL_NAME}`;
  const REPOSITORY = '3316891527/OperitAI-Theme-Dev-Docs';
  const ROOT_FILES = ['README.md', 'index.md', 'SKILL.md', 'NOTICE.md', 'LICENSE', 'COPYING'];
  const ASSET_ROOT = 'theme-dev';
  const File = Java.type('java.io.File');
  const FileInputStream = Java.type('java.io.FileInputStream');
  const FileOutputStream = Java.type('java.io.FileOutputStream');
  const ByteStreams = Java.type('kotlin.io.ByteStreamsKt');
  const Os = Java.type('android.system.Os');
  const OsConstants = Java.type('android.system.OsConstants');
  const Url = Java.type('java.net.URL');
  const BufferedInputStream = Java.type('java.io.BufferedInputStream');
  const ZipInputStream = Java.type('java.util.zip.ZipInputStream');
  const Channels = Java.type('java.nio.channels.Channels');
  const InstallerFiles = Java.type('com.ai.assistance.operit.util.SandboxPackageInstallerFiles');
  const AssetCopyUtils = Java.type('com.ai.assistance.operit.util.AssetCopyUtils');
  const context = Java.getApplicationContext();

  function logStep(message) {
    ThemeDevInstallerState.logs.push(message);
    console.log(message);
  }

  function ensureDirectory(directory) {
    if (!directory.exists() && !directory.mkdirs()) throw new Error(`Cannot create directory: ${directory}`);
    if (!directory.isDirectory()) throw new Error(`Not a directory: ${directory}`);
  }

  function relativePath(path) {
    if (typeof path !== 'string' || path.includes('\\') || path.includes('\0') ||
        path.split('/').some(part => part === '' || part === '.' || part === '..')) {
      throw new Error(`Invalid repository path: ${path}`);
    }
    return path;
  }

  function copyFile(source, target) {
    ensureDirectory(target.getParentFile());
    const input = new FileInputStream(source);
    try {
      const output = new FileOutputStream(target);
      try { ByteStreams.copyTo(input, output, 8192); } finally { output.close(); }
    } finally {
      input.close();
    }
  }

  // 仅替换安装器管理的资料，保留技能目录中的自定义脚本与其他文件。
  function copyExisting(directory, output, prefix = '') {
    const children = directory.listFiles();
    if (children === null) throw new Error(`Cannot list directory: ${directory}`);
    const managed = [...ROOT_FILES, 'references', 'scripts/install_or_update.js', 'install-manifest.json'].map(path => path.toLowerCase());
    for (let index = 0; index < children.length; index += 1) {
      const source = children[index];
      const name = prefix + String(source.getName());
      if (managed.includes(name.toLowerCase())) continue;
      // Path 实现了 Iterable，过桥转换时会递归展开。直接读取文件自身的模式。
      if (OsConstants.S_ISLNK(Os.lstat(source.getAbsolutePath()).st_mode)) {
        throw new Error(`Symbolic link is not supported: ${source}`);
      }
      const target = new File(output, String(source.getName()));
      if (source.isDirectory()) {
        ensureDirectory(target);
        copyExisting(source, target, name + '/');
      } else if (source.isFile()) copyFile(source, target);
      else throw new Error(`Not a regular file: ${source}`);
    }
  }

  async function requestJson(url) {
    const response = await Tools.Net.http({
      url, method: 'GET', headers: {
        Accept: 'application/vnd.github+json',
        'User-Agent': 'Operit-Theme-Installer',
        'X-GitHub-Api-Version': '2022-11-28'
      }
    });
    if (response.statusCode !== 200) {
      throw new Error(`HTTP ${response.statusCode}: ${url}: ${response.content.slice(0, 300)}`);
    }
    return JSON.parse(response.content);
  }

  // 同一份技能的文档、示例和机器清单必须来自同一次提交，安装器只取自 APK。
  async function repositorySnapshot(destination) {
    const api = `https://api.github.com/repos/${REPOSITORY}`;
    const branch = await requestJson(`${api}/branches/main`);
    const revision = branch.commit.sha;
    if (!/^[0-9a-f]{40}$/.test(revision)) throw new Error('Invalid theme documentation revision');
    const tree = await requestJson(`${api}/git/trees/${revision}?recursive=1`);
    if (tree.truncated !== false || !Array.isArray(tree.tree)) throw new Error('Incomplete documentation tree');
    const seen = new Set();
    const files = [];
    let total = 0;
    for (const entry of tree.tree) {
      if (entry.type === 'tree') continue;
      const path = relativePath(entry.path);
      if (entry.type !== 'blob' || entry.mode !== '100644' || !/^[0-9a-f]{40}$/.test(entry.sha) ||
          !Number.isSafeInteger(entry.size) || entry.size < 0 || entry.size > 8 * 1024 * 1024 ||
          (!ROOT_FILES.includes(path) && !path.startsWith('references/'))) {
        throw new Error(`Unexpected theme documentation entry: ${path}`);
      }
      total += entry.size;
      if (total > 32 * 1024 * 1024 || files.length >= 512) throw new Error('Documentation size limit exceeded');
      if (seen.has(path.toLowerCase())) throw new Error(`Duplicate documentation entry: ${path}`);
      seen.add(path.toLowerCase());
      files.push({ path, size: entry.size, sha: entry.sha, destination: `${destination}/${path}` });
    }
    for (const path of [...ROOT_FILES, 'references/theme_authoring_guide.md', 'references/theme_script_api.md',
      'references/capabilities.json', 'references/oktheme.d.ts', 'references/starter.oktheme',
      'references/starter/manifest.json', 'references/starter/assets/main.js', 'references/starter/theme.json']) {
      if (!files.some(file => file.path === path && file.size > 0)) throw new Error(`Missing required file: ${path}`);
    }
    return { repository: REPOSITORY, revision, files };
  }

  function extractVerifiedFile(archive, source, item) {
    const target = new File(item.destination);
    ensureDirectory(target.getParentFile());
    const output = new FileOutputStream(target);
    try {
      // 只写入 Git 树记录的长度，并读取到条目末尾以触发 ZIP 校验。
      const channel = output.getChannel();
      let copied = 0;
      while (copied < item.size) {
        const count = channel.transferFrom(source, copied, item.size - copied);
        if (count === 0) break;
        copied += count;
      }
      if (archive.read() !== -1) throw new Error(`Downloaded size mismatch: ${item.path}`);
    } finally {
      output.close();
    }
    InstallerFiles.verifyGitBlob(item.destination, item.size, item.sha);
  }

  function downloadSnapshot(snapshot) {
    const url = `https://codeload.github.com/${snapshot.repository}/zip/${snapshot.revision}`;
    const archiveRoot = `${snapshot.repository.split('/')[1]}-${snapshot.revision}/`;
    const remaining = new Map(snapshot.files.map(item => [archiveRoot + item.path, item]));
    const connection = new Url(url).openConnection();
    try {
      connection.setRequestMethod('GET');
      connection.setConnectTimeout(15000);
      connection.setReadTimeout(30000);
      connection.setInstanceFollowRedirects(false);
      logStep(`Downloading archive -> ${snapshot.repository}@${snapshot.revision}`);
      const status = connection.getResponseCode();
      if (status !== 200) throw new Error(`HTTP ${status}: ${url}`);
      const archive = new ZipInputStream(new BufferedInputStream(connection.getInputStream()));
      try {
        const source = Channels.newChannel(archive);
        for (let entry = archive.getNextEntry(); entry !== null; entry = archive.getNextEntry()) {
          if (entry.isDirectory()) continue;
          const name = String(entry.getName());
          const item = remaining.get(name);
          if (!item) throw new Error(`Unexpected or duplicate archive entry: ${name}`);
          extractVerifiedFile(archive, source, item);
          remaining.delete(name);
        }
        if (remaining.size !== 0) {
          const first = remaining.values().next().value;
          throw new Error(`Incomplete archive: ${snapshot.repository}: missing ${first.path} (${remaining.size} files)`);
        }
      } finally {
        archive.close();
      }
      return snapshot.files.length;
    } finally {
      connection.disconnect();
    }
  }

  function publish(stage, root, backup) {
    ensureDirectory(root.getParentFile());
    let previous = false;
    if (root.exists()) {
      ensureDirectory(backup.getParentFile());
      if (!root.renameTo(backup)) throw new Error(`Cannot preserve current skill: ${root}`);
      previous = true;
    }
    if (!stage.renameTo(root)) {
      // 切换失败恢复原目录并报告失败，不能把资料缺失伪装成安装成功。
      if (previous && !backup.renameTo(root)) throw new Error(`Cannot publish skill or restore original; original is at ${backup}`);
      throw new Error(`Cannot publish verified skill: ${stage}`);
    }
    return previous ? String(backup.getAbsolutePath()) : null;
  }

  async function run() {
    const id = String(Java.type('java.util.UUID').randomUUID().toString());
    const root = new File(SKILL_ROOT);
    const stage = new File(`${OPERIT_ROOT}/.skill-install/${SKILL_NAME}/${id}`);
    const backup = new File(`${OPERIT_ROOT}/.skill-backups/${SKILL_NAME}/${id}`);
    const stagePath = String(stage.getAbsolutePath());
    if (!stage.mkdirs()) throw new Error(`Cannot create a new staging directory: ${stagePath}`);
    ThemeDevInstallerState.stagingRoot = stagePath;
    logStep(`Preparing complete skill -> ${stage}`);
    const docs = await repositorySnapshot(stagePath);
    const verified = downloadSnapshot(docs);
    const skill = await Tools.Files.read({ path: `${stagePath}/SKILL.md`, environment: 'android' });
    if (!skill || !/^---\r?\nname: Operit_Theme_DEV\r?\ndescription: [^\r\n]+\r?\n---(?:\r?\n|$)/.test(skill.content)) {
      throw new Error('Invalid theme SKILL.md identity');
    }
    AssetCopyUtils.INSTANCE.copyAssetToFile(context, `${ASSET_ROOT}/scripts/install_or_update.js`, new File(stage, 'scripts/install_or_update.js'), true);
    // 下载完成后才复制自定义文件，避免把整个下载期间的修改留在旧快照中。
    if (root.exists()) copyExisting(root, stage);
    const manifest = {
      skill_name: SKILL_NAME,
      installation_verified: true,
      installed_at: new Date().toISOString(),
      documentation_repository: docs.repository,
      documentation_revision: docs.revision,
      documentation_count: docs.files.length,
      documentation_verified_count: verified,
      documentation_files: docs.files.map(({ path, size, sha }) => ({ path, size, sha }))
    };
    const write = await Tools.Files.write(`${stagePath}/install-manifest.json`, JSON.stringify(manifest, null, 2), false, 'android');
    if (write.successful !== true) throw new Error(`Cannot write installation manifest: ${write.details}`);
    const previousRoot = publish(stage, root, backup);
    ThemeDevInstallerState.stagingRoot = null;
    logStep(`Installed and verified ${verified} theme documentation files`);
    return {
      success: true,
      message: `${SKILL_NAME} installed or updated successfully.`,
      data: {
        ...manifest,
        skill_root: SKILL_ROOT,
        references_dir: `${SKILL_ROOT}/references`,
        docs_dir: `${SKILL_ROOT}/references`,
        scripts_dir: `${SKILL_ROOT}/scripts`,
        manifest_path: `${SKILL_ROOT}/install-manifest.json`,
        backup_root: previousRoot,
        downloaded_count: verified,
        logs: ThemeDevInstallerState.logs
      }
    };
  }

  return { run };
})();

ThemeDevInstaller.run().then(complete).catch(async error => {
  console.error(error);
  // 只清理本次新建且未发布的暂存目录。旧目录及切换失败时的备份不参与清理。
  const stage = ThemeDevInstallerState.stagingRoot;
  if (stage !== null) {
    try {
      const cleanup = await Tools.Files.deleteFile(stage, true, 'android');
      if (!cleanup.successful) throw new Error(cleanup.details);
      ThemeDevInstallerState.stagingRoot = null;
    } catch (cleanupError) {
      console.error(cleanupError);
      ThemeDevInstallerState.logs.push(`Cannot remove staging directory ${stage}: ${cleanupError}`);
    }
  }
  complete({ success: false, message: String(error), data: {
    skill_name: 'Operit_Theme_DEV',
    staging_root: ThemeDevInstallerState.stagingRoot,
    logs: ThemeDevInstallerState.logs
  } });
});
