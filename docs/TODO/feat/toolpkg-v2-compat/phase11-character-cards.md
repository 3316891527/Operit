# 第十一阶段 · 角色卡 95 项契约与原生映射方案

**这是设计清单，不是实现或授权表。** 二代 `e5b7d9ac2af7f96f57489942421dd7cad5da6223` 的 `com.operit.character_cards` 版本 `0.2.16`，清单 API `2.0.1`。Kong 本阶段不注册这个 ID，不提供 95 个方法中的任何一个，不读取或写入角色卡、对话、记忆。不把参考版本当成实现版本。继续使用原 `ToolPkg.callDependency(packageName, methodName, payload)`，不新增插件协议、替身安装包、独立业务库或 JS 宿主后门。

## 核对口径与风险

- 在二代 `plugins/packages/buildin/character_cards/src/` 的 `main.ts`、`public-api.ts`、`ui-contributions.ts`、`ui-sidebar.ts` 扫描包含泛型和普通写法的 `ToolPkg.registerApi`，按登记名和处理函数一一核对。表中 `文件:行` 省略 `.ts`。输入输出取 `api.ts` 的 `DomainOperations`、直接处理函数和 `group-execution/public-turn.ts`，不是按客户端便利函数数量统计。`groupTurn` 的三种 action 只算一项。校验和副作用另看 `domain.ts`、`operations.ts`、`repository.ts`、`storage/chats.ts`、`service-runtime.ts`、`selection-application.ts`。
- `memory` 42、`chat` 17、`character` 12、`group` 11、`activePrompt` 6、`tag` 5、`avatar` 1、`snapshot` 1。**95 个登记名中 9 个仅限宿主**，其余 86 也并非无条件允许第三方访问。宿主路径不进入依赖导出表；仅靠载荷里写 `host` 或 `callerPackage` 不能获取宿主身份。组轮次还需以调用包隔离请求。
- 表中权限为拟议业务类别，不是新公开 API、已存在的权限常量或一次授权全部放行。每项先核验引擎身份、强或可选声明、版本、当前运行资格和通用依赖权限，再核验列出的业务权限、对象与范围。跨所有者访问、删除、批量恢复、模型调用和文档外发需单独确认；等待后再次查同一代身份，写前核对版本与对象。对已提交的副作用不能以丢弃迟到回执代替事务或取消。
- **评估**：`映射` 有对应业务操作但仍需字段、权限及行为对照；`补齐` 缺少等价字段、事务、调度或协议；`封存` 在身份或敏感数据边界解决前不可对外提供。三者均未实现。无法保证完整结果时不注册，不以空对象、零计数、伪造成功、默认卡或样例数据填补。`EmptyParams` 是 `{}`，`IdParams` 是 `{id:string}`，`OwnerParams` 是 `{ownerKey:string}`。省略可选字段与显式 `null` 不等价。除表中允许空值的分支外，格式错、缺失必需实体、越权、无法投影等均失败；空列表只代表有效查询确实没有记录。

## 数据权威与转换约束

以下代号仅用于表格。路径均相对 Kong 的 `app/src/main/java/com/ai/assistance/operit`。宿主业务不依赖 Compose 组件，也不把聊天界面当数据库。

- `卡/组/选/标`：`data/preferences/CharacterCardManager`、`CharacterGroupCardManager`、`ActivePromptManager`、`PromptTagManager`。卡记录按稳定 ID、名字、描述、设定、开场白、聊天/语音补充、标签、定制提示、备注、工具访问、时间分别转换。Kong 的模型配置 ID 和索引不是二代 provider/model 二元组；头像、主题、TTS、召回、主库、额外挂载及 `sortOrder` 要从真实绑定取得或单独补齐。`CharacterRecord` 的参考声明未列 `isDefault`，而 Worldbook 会读该属性；Kong 有这个字段，不据此擅自扩大二代类型，先以原包实测缺省值。组成员按 `characterCardId/orderIndex` 校验；标签类型是 `TONE/CHARACTER/FUNCTION/CUSTOM`。时间戳不以本次请求时间替代原创建时间。
- `会`：`data/repository/ChatHistoryManager` 与 `data/model/ChatHistory`。现有 `characterCardName`、`characterGroupId` 不能天然区分无绑定和显式 `model:chat`，同名和改名也不能保证 `card:<id>` 稳定。需由原生会话元数据维护可空的显式选择，迁移时遇歧义拒绝猜测；与 `group:<id>`、模型态互斥。`chatId:null` 表示当前全局选择，具体聊天没有关联时的展示遵循 `chat-storage.ts` 模型模式，不偷偷套用全局卡。
- `库/路`：`data/preferences/UserPreferencesManager` 的记忆空间目录、`data/memory/MemorySpaceRouting` 和角色绑定。二代 `character:<id>` 与 `shared:<id>` 必须分别解析且验证存在；Kong 跟随全局或固定空间不等价于私有主库、共享主库及多重挂载。必须先解决稳定所有权、读写方向及隔离；不按名称猜库，不把全部个人空间冒充共享库，不因读取而建库。
- `忆/档/配`：`data/repository/MemoryRepository`、`data/preferences/MemorySpaceProfileDocumentRepository`、`MemorySearchSettingsPreferences`。实体 ID、UUID、标题、所有者不可混用。页面支持 `after/offset/limit/folderPath/ids/titles`；记忆含标签、属性、文档标记、文件夹、时间和权重，不能只返回正文。文档与路径必须是受控资源；真实密钥、请求头、私有路径不下发。参考快照和设置类型含凭据，未有安全等价契约前封存相关方法。
- `候/提/重/查`：`data/repository/MemoryAutoSaveCandidateRepository`、`core/memory/extraction/ConversationMemoryExtractor`、`ChatMemoryRebuildManager`、`core/tools/builtin/memory/MemoryQueryToolExecutor`。需为候选、快照、进度、取消建立调用方及所有者作用域，禁止把全局作业当某个调用方的作业。`配置/草稿/轮次/展示` 表示原生业务还需补的职责，不是已经存在的类。

## 角色卡（12）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 1 | `character.list`<br>`characterListApi`<br>public-api:552 | `EmptyParams` → `CharacterRecord[]` | 卡.getAllCharacterCards | 卡读 / 补齐 | 两卡排序、默认卡、空目录；完整记录逐字段对照，不能只返回四列。 |
| 2 | `character.reorder`<br>`characterReorderApi`<br>public-api:553 | `{ ids: string[] }` → `CharacterRecord[]` | 卡·顺序元数据 | 卡写 / 补齐 | 必须恰好覆盖所有现存 ID 一次；缺项或重复整体拒绝，重启后顺序保持，仅改动项更新时间。 |
| 3 | `character.get`<br>`characterGetApi`<br>public-api:554 | `IdParams` → `CharacterRecord` | 卡.getCharacterCard | 卡读 / 补齐 | 先在真实目录验证 ID 存在且唯一；改名后按原 ID 仍可查，不存在不能变成默认卡。 |
| 4 | `character.create`<br>`characterCreateApi`<br>public-api:555 | `{ values: CharacterCreate }` → `CharacterRecord` | 卡.createCharacterCard | 卡写 / 补齐 | 要求名称，验证标签、模型与库引用；新建后重读完整记录，失败无孤立资源。 |
| 5 | `character.update`<br>`characterUpdateApi`<br>public-api:556 | `{ id: string; changes: CharacterChanges }` → `CharacterRecord` | 卡.updateCharacterCard | 卡写 / 补齐 | 对原记录合并 changes，ID 不变；只改备注不能清空头像、标签或工具范围。 |
| 6 | `character.delete`<br>`characterDeleteApi`<br>public-api:557 | `IdParams` → `{ id: string; deleted: boolean }` | 卡+组+选+会+库 | 卡删+库删 / 补齐 | 删除活动卡要清理成员、失效选择及私有库；空组解除选择，不能误删共享库，默认卡保护冲突先阻断。 |
| 7 | `character.setActive`<br>`characterSetActiveApi`<br>public-api:558 | `IdParams` → `ActivationResult` | 选+卡.setActiveCharacterCard | 切换 / 映射 | 验证存在，结果 type=character_card 且 active=true；核对模型、主题联动，不改变无关会话绑定。 |
| 8 | `character.combine`<br>`characterCombineApi`<br>public-api:559 | `{ id: string; promptFunctionType?: "CHAT" \| "VOICE"; additionalTagIds?: string[] }` → `{ id: string; promptFunctionType: "CHAT" \| "VOICE"; additionalTagIds: string[]; prompt: string }` | 卡.combinePrompts+标 | 提示读 / 映射 | 缺省 CHAT 和空追加标签；对照 VOICE、标签次序和重复 ID，组合不落库，不把备注拼入提示。 |
| 9 | `character.export`<br>`characterExportApi`<br>public-api:560 | `{ id: string; format: CharacterFormat }` → `{ id: string; format: CharacterFormat; content: string }` | 卡.exportCharacterCardToTavernJson+标 | 卡外发 / 补齐 | 分别比较 operit 与 tavern 的内容、标签、转义；返回 content 而非磁盘文件名。 |
| 10 | `character.import`<br>`characterImportApi`<br>public-api:561 | `{ format: CharacterFormat; content: string; avatarBase64?: string }` → `CharacterRecord` | 卡.createCharacterCardFromTavernJson/PNG+标 | 卡导入 / 补齐 | 验证格式、标签复用、可选头像字节和大小；非法 Base64 不残留半张卡。 |
| 11 | `character.exportBackup`<br>`characterExportBackupApi`<br>public-api:562 | `EmptyParams` → `{ content: string }` | 卡.exportAllCharacterCardsToBackupFile | 卡外发 / 补齐 | 比较二代备份文档和附件引用，输出内容字符串，不产生未授权下载目录副作用。 |
| 12 | `character.importBackup`<br>`characterImportBackupApi`<br>public-api:563 | `{ content: string }` → `BackupImportResult` | 卡.importAllCharacterCardsFromBackupContent | 卡恢复 / 补齐 | 校验整份备份再提交；新建、更新、跳过与总数对账，失败保持旧卡与绑定。 |

## 角色组（11）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 13 | `group.list`<br>`groupListApi`<br>public-api:564 | `EmptyParams` → `GroupRecord[]` | 组.getAllCharacterGroupCards | 组读 / 补齐 | 验证每组 ID、头像、主题、成员与排序；两个同名成员按卡 ID 区分。 |
| 14 | `group.get`<br>`groupGetApi`<br>public-api:565 | `IdParams` → `GroupRecord` | 组.getCharacterGroupCard | 组读 / 补齐 | 空返回转为缺组错误；对照成员顺序与缺失头像的可空语义。 |
| 15 | `group.create`<br>`groupCreateApi`<br>public-api:566 | `{ values: GroupCreate }` → `GroupRecord` | 组.createCharacterGroupCard | 组写 / 补齐 | 验证名称、成员卡 ID 和顺序；无效成员不得创建不完整组。 |
| 16 | `group.update`<br>`groupUpdateApi`<br>public-api:567 | `{ id: string; changes: GroupChanges }` → `GroupRecord` | 组.updateCharacterGroupCard | 组写 / 补齐 | 保留原 ID 及未指定字段；仅改名称后成员顺序和主题不变。 |
| 17 | `group.delete`<br>`groupDeleteApi`<br>public-api:568 | `IdParams` → `{ id: string; deleted: boolean }` | 组.deleteCharacterGroupCard+会+选 | 组删 / 补齐 | 活动组移除后回到模型态，清理该选择的会话绑定与草稿；成员卡仍存在。 |
| 18 | `group.setActive`<br>`groupSetActiveApi`<br>public-api:569 | `IdParams` → `ActivationResult` | 组.setActiveCharacterGroupCard+选 | 切换 / 映射 | 真实组激活后 type=character_group；不可执行的组不能报告成功。 |
| 19 | `group.duplicate`<br>`groupDuplicateApi`<br>public-api:570 | `{ id: string; newName?: string }` → `GroupRecord` | 组.duplicateCharacterGroupCard | 组写 / 补齐 | 新 ID，独立成员集合；同时测显式新名、缺省名及重名校验，不覆盖原组。 |
| 20 | `group.export`<br>`groupExportApi`<br>public-api:571 | `IdParams` → `{ id: string; content: string }` | 组.getCharacterGroupCard | 组外发 / 补齐 | 导出规范 GroupRecord JSON，成员 ID 和 orderIndex 经解析不变，不以卡备份代替。 |
| 21 | `group.import`<br>`groupImportApi`<br>public-api:572 | `{ content: string }` → `GroupRecord` | 组.createCharacterGroupCard | 组导入 / 补齐 | 对单组文档解码并创建新记录；缺卡及乱码失败，不自动创建假成员。 |
| 22 | `group.exportBackup`<br>`groupExportBackupApi`<br>public-api:573 | `EmptyParams` → `{ content: string }` | 组.getAllCharacterGroupCards | 组外发 / 补齐 | 按二代备份封装 characterGroups，零组与多组均可往返，不能混用单组文件。 |
| 23 | `group.importBackup`<br>`groupImportBackupApi`<br>public-api:574 | `{ content: string }` → `BackupImportResult` | 组·批量恢复 | 组恢复 / 补齐 | 先验证引用与冲突；核对 new/updated/skipped/total，异常不半写。 |

## 全局选择（6）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 24 | `activePrompt.setModel`<br>`activePromptSetModelApi`<br>public-api:575 | `EmptyParams` → `ActivationResult` | 选.setActivePrompt | 切换 / 映射 | 不需要卡 ID；回读 Model.id=chat，确认 type=model，不删除卡或会话。 |
| 25 | `activePrompt.get`<br>`activePromptGetApi`<br>public-api:576 | `EmptyParams` → `ActivePromptRecord` | 选.getActivePrompt | 选择读 / 映射 | 输出 CharacterCard、CharacterGroup 或 Model 的单键对象；模型 id 固定 chat，不输出绑定字符串。 |
| 26 | `activePrompt.setCard`<br>`activePromptSetCardApi`<br>public-api:577 | `IdParams` → `ActivationResult` | 选.setActivePrompt+卡 | 切换 / 映射 | 与 character.setActive 共用激活事务；无效 ID 不改当前选择。 |
| 27 | `activePrompt.setGroup`<br>`activePromptSetGroupApi`<br>public-api:578 | `IdParams` → `ActivationResult` | 选.setActivePrompt+组 | 切换 / 映射 | 与 group.setActive 共用激活事务；组选择不能变成第一位成员。 |
| 28 | `activePrompt.activateForChat`<br>`activePromptActivateForChatApi`<br>public-api:579 | `{ characterCardName: string \| null; characterGroupId: string \| null }` → `{ characterCardName: string \| null; characterGroupId: string \| null; updated: boolean }` | 选.activateForChatBinding | 切换 / 补齐 | 仅允许明确卡名或组 ID 二选一，重名、都空、同时指定报错；不持久化会话选择。 |
| 29 | `activePrompt.resolvedCard`<br>`activePromptResolvedCardApi`<br>public-api:580 | `EmptyParams` → `IdParams` | 选.getActivePrompt+卡 | 选择读 / 映射 | 仅活动卡返回有效 ID；模型和组均报错，不能直接采用发送时推定的参与者。 |

## 提示标签（5）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 30 | `tag.list`<br>`tagListApi`<br>public-api:581 | `EmptyParams` → `TagRecord[]` | 标.getAllTags | 标签读 / 映射 | 返回所有合法类型和 promptContent，空列表和自定义标签分别验收。 |
| 31 | `tag.get`<br>`tagGetApi`<br>public-api:582 | `IdParams` → `TagRecord` | 标.getPromptTagFlow | 标签读 / 映射 | 校验精确 ID；被删除标签不能返回一个新默认对象。 |
| 32 | `tag.create`<br>`tagCreateApi`<br>public-api:583 | `{ values: TagCreate }` → `TagRecord` | 标.createPromptTag | 标签写 / 映射 | 要求名称并校验类型；核对持久化 ID、提示内容和时间，不隐式按内容合并。 |
| 33 | `tag.update`<br>`tagUpdateApi`<br>public-api:584 | `{ id: string; changes: TagChanges }` → `TagRecord` | 标.updatePromptTag | 标签写 / 映射 | 仅改描述时保留原提示、类型及卡引用；禁止重写 ID。 |
| 34 | `tag.delete`<br>`tagDeleteApi`<br>public-api:585 | `IdParams` → `{ id: string; deleted: boolean }` | 标.deletePromptTag+卡 | 标签删+卡写 / 补齐 | 两卡共享同一标签，删除只清理该 ID 并更新受影响时间，组合提示不再含已删标签。 |

## 会话与宿主生命周期（17）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 35 | `chat.sidebar.prepare`<br>`chatSidebarPrepareApi`<br>main:62 | `{ chats: SidebarChatSummary[] }` → `{ entries: { entryId: string; data: PreparedSidebar }[] }` | 会+展示·侧栏 | 宿主 / 封存 | 仅宿主传入的会话摘要可参与；对照空目录、分组与 entries 的 entryId/data，无权限时拒绝。 |
| 36 | `chat.identity`<br>`chatIdentityApi`<br>public-api:119 | `ChatIdentityRequest` → `ChatDisplayIdentity \| null` | 会+选+卡+组 | 会话读 / 补齐 | 只接受 chatId 一个键；模型态返回 null，非模型返回 title 与可空头像，不创建聊天。 |
| 37 | `chat.presentation`<br>`chatPresentationApi`<br>public-api:120 | `ChatIdentityRequest` → `ChatPresentation` | 会+选+展示 | 会话读 / 补齐 | 模型态为 kind=model、identity=null、participants=[]；组态返回真实成员顺序、姓名与头像，测试全局和已绑定聊天。 |
| 38 | `chat.groupTurn`<br>`groupTurnApi`<br>public-api:121 | `ChatGroupTurnRequest` → `ChatGroupTurnStatus` | 会+组+轮次 | 会话执行+模型 / 补齐 | start 校验文本与附件；按调用包、chatId、requestId 绑定，重复键或同聊并发拒绝，异包不可查询或取消，详见下文。 |
| 39 | `chat.configuration.resolve`<br>`chatConfigurationResolveApi`<br>public-api:122 | `ChatConfigurationRequest` → `ChatConfigurationResult` | 会+配置 | 宿主 / 封存 | 按 display/execution 分流；已有聊天从权威绑定重建 selection，不采信传入的旧选择。缺参与者时执行不能猜测。 |
| 40 | `chat.configuration.delete`<br>`chatConfigurationDeleteApi`<br>public-api:123 | `{ chatId: string }` → `{ deleted: true }` | 会+配置 | 宿主 / 封存 | 无绑定也返回 deleted=true；删除已有绑定需核验回执 ID，不删除会话正文。 |
| 41 | `chat.configuration.binding.find`<br>`chatConfigurationBindingFindApi`<br>public-api:124 | `{ chatId: string }` → `ChatBindingRecord \| null` | 会·显式选择 | 会话读 / 补齐 | 无绑定返回 null；明确 model:chat 返回记录，两者不能合并。覆盖改名和同名卡。 |
| 42 | `chat.configuration.binding.read`<br>`chatConfigurationBindingReadApi`<br>public-api:125 | `{ chatId: string }` → `ChatBindingRecord` | 会·显式选择 | 会话读 / 补齐 | 无绑定抛错而非 null；读取不改全局活动对象，不替换成当前聊天。 |
| 43 | `chat.configuration.binding.write`<br>`chatConfigurationBindingWriteApi`<br>public-api:126 | `ChatBindingRecord` → `ChatBindingRecord` | 会+选·选择应用 | 会话写 / 补齐 | 校验聊天存在、前缀和稳定 ID；确认写后重读、选择应用与失败原子性，不能只改角色名。 |
| 44 | `chat.configuration.binding.applyActive`<br>`chatConfigurationBindingApplyActiveApi`<br>public-api:127 | `{ chatId: string }` → `ChatBindingRecord` | 选+会 | 会话写 / 补齐 | 将操作时的活动选择固定到指定聊天；随后全局切卡不追改此绑定。 |
| 45 | `chat.configuration.binding.delete`<br>`chatConfigurationBindingDeleteApi`<br>public-api:128 | `{ chatId: string }` → `{ chatId: string; deleted: boolean }` | 会·显式选择 | 会话写 / 补齐 | 同一绑定删两次分别返回 deleted=true、false；保留 chatId 与聊天内容，区别宿主删除。 |
| 46 | `chat.configuration.draft.resolve`<br>`chatConfigurationDraftResolveApi`<br>public-api:533 | `ChatConfigurationRequest` → `ChatConfigurationResult` | 会+草稿 | 宿主 / 封存 | 非空 chatId 且 purpose=display；只读准备好的草稿，find 此时仍看不到已提交选择。 |
| 47 | `chat.configuration.draft.commit`<br>`chatConfigurationDraftCommitApi`<br>public-api:534 | `{ chatId: string }` → `{ committed: true }` | 会+草稿 | 宿主 / 封存 | 确认创建后发布对应草稿；只有提交成功才返回 committed=true，核验错 ID 和重复回执。 |
| 48 | `chat.configuration.draft.abort`<br>`chatConfigurationDraftAbortApi`<br>public-api:535 | `{ chatId: string }` → `{ aborted: true }` | 会+草稿 | 宿主 / 封存 | 复用旧聊天或取消创建时清除该草稿，返回 aborted=true；不删别的草稿或原绑定。 |
| 49 | `chat.model.selection`<br>`chatModelSelectionApi`<br>ui-contributions:230 | `{ chatId: string \| null; defaultModelBinding: ChatModelBinding }` → `ModelSelection` | 会+卡+配置 | 宿主 / 封存 | 对照空 chatId 与已绑定会话，沿用输入的默认模型绑定及原生模型目录，不返回服务凭据。 |
| 50 | `chat.context.actions`<br>`chatContextActionsApi`<br>ui-contributions:231 | `{ chatId: string \| null }` → `ContextActions` | 会+展示·上下文 | 宿主 / 封存 | 空聊天与组聊天动作逐项比较；只能指向宿主登记的行为，不执行载荷代码。 |
| 51 | `chat.list.sections`<br>`chatListSectionsApi`<br>ui-contributions:232 | `{ chats: ChatSummary[] }` → `ListSections` | 会+展示·列表 | 宿主 / 封存 | 仅处理给定摘要，验证分区、顺序和空集合，不扩展读取其他聊天。 |

## 默认头像（1）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 52 | `avatar.default`<br>`defaultAvatarApi`<br>public-api:532 | `EmptyParams` → `string` | 原生默认头像+受控资源 | 资源读 / 补齐 | 只接受空对象；应得到依赖方能读的默认头像资源引用，验证授权范围、解码与撤销，不能返回裸资源整数。 |

## 全量快照（1）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 53 | `snapshot`<br>`snapshotApi`<br>public-api:551 | `EmptyParams` → `SnapshotRecord` | 卡+组+标+选+库+模型/TTS/工具目录 | 敏感聚合 / 封存 | 一致快照包含目录、ownerKey、活动项和工具范围；TTS 记录含密钥与请求头，禁止透传，也不填假数据冒充完整结果。 |

## 记忆、文档与作业（42）

| # | 注册名、处理函数与注册行 | 输入 → 输出 | Kong 权威来源或待补边界 | 资格 / 评估 | 关键语义与验收样本 |
|---:|---|---|---|---|---|
| 54 | `memory.query`<br>`memoryQueryApi`<br>public-api:536 | `MemoryQueryRequest` → `MemoryQueryResult` | 查+路+忆 | 记忆读 / 补齐 | 按 participantId 解析主体，验证 query、limit 与可空 snapshotId；同一快照去重计数、文档块、跨调用包隔离。 |
| 55 | `memory.searchWithOptions`<br>`memorySearchWithOptionsApi`<br>public-api:537 | `MemorySearchOptions` → `{ ownerKey: string; items: MemoryRecord[]; documents: ({ memoryId: string } & DomainOperations["memory.chunks"]["output"])[]; excludedBySnapshotCount: number }` | 忆.searchMemoriesLimited+文档检索 | 记忆读 / 补齐 | 核对文件夹、时间上下界、相关度、排除 ID、数量和文档命中；excludedBySnapshotCount 必须来自真实去重。 |
| 56 | `memory.chunks`<br>`memoryChunksApi`<br>public-api:538 | `OwnerParams & { memoryId: string; query: string; count: number; start?: number }` → `{ total: number; chunks: { id: string; memoryUuid: string; chunkIndex: number; content: string }[] }` | 忆.searchChunksInDocument/getChunksByRange | 文档读 / 映射 | 按 owner 与 memoryId 查块；对照 query、start、count、总数和末页，不越库读同名文档。 |
| 57 | `memory.candidate.enqueue`<br>`memoryCandidateEnqueueApi`<br>public-api:539 | `{ chatId: string; timestamp: number; variantIndex: number; sourceType: "reply_finalized_auto" \| "selected_user_message"; ownerKey: string \| null }` → `{ owners: string[]; candidateIds: string[] }` | 候.enqueue/enqueueSelectedUserMessages | 会话读+候选写 / 补齐 | 按时间戳、消息变体、来源定位，ownerKey 可空不等于全库；重复提交核对候选 ID 与所有者。 |
| 58 | `memory.embeddings.rebuild`<br>`memoryEmbeddingsRebuildApi`<br>public-api:540 | `{ ownerKey: string }` → `number` | 忆.rebuildVectorIndices+配 | 重建+模型 / 补齐 | 只处理指定库，确认调用成本、维度与返回数字的计数口径；失败不冒充成功或覆盖旧索引。 |
| 59 | `memory.rebuild.cancel`<br>`memoryRebuildCancelApi`<br>public-api:541 | `{ ownerKey: string }` → `MemoryRebuildProgress` | 重.cancel | 重建控制 / 补齐 | 仅可取消授权范围内的任务；取消与完成竞态下回读最终进度，不能误停全局作业。 |
| 60 | `memory.rebuild.progress`<br>`memoryRebuildProgressApi`<br>public-api:542 | `{ ownerKey: string }` → `MemoryRebuildProgress` | 重·进度快照 | 重建读 / 补齐 | 区分空闲、运行、取消、完成与失败；聊天、窗口、源消息、失败数及错误字段须同一时点。 |
| 61 | `memory.candidates.retryFailed`<br>`memoryCandidatesRetryFailedApi`<br>public-api:543 | `{ ownerKey: string }` → `{ retried: number }` | 候.markPending | 候选写 / 补齐 | 仅把该库失败项移回待处理，retry 计数不含运行中及其他库，重复操作不重复排队。 |
| 62 | `memory.candidates.clearFailed`<br>`memoryCandidatesClearFailedApi`<br>public-api:544 | `{ ownerKey: string }` → `{ cleared: number }` | 候.deleteCandidates | 候选删 / 补齐 | 只删匹配库的失败项，返回真实清理数；不能删除尚待处理候选或聊天。 |
| 63 | `memory.rebuild.start`<br>`memoryRebuildStartApi`<br>public-api:545 | `{ ownerKey: string; rebuild: MemoryRebuild }` → `MemoryRebuildProgress` | 重.startForMemorySpace | 重建+模型 / 补齐 | 验证 chatIds、窗口大小与起止边界，拒绝重叠工作；返回首个进度而非假定完成。 |
| 64 | `memory.categorize`<br>`memoryCategorizeApi`<br>public-api:546 | `{ ownerKey: string }` → `number` | 提.autoCategorizeMemoriesAsync | 记忆写+模型 / 补齐 | 异步触发不等于有结果；拿到真实处理数量才能兑现 number，核对失败时部分写入。 |
| 65 | `memory.chat.update`<br>`memoryChatUpdateApi`<br>public-api:547 | `{ ownerKey: string; chatId: string }` → `MemoryExtractionResult` | 会+提.saveMemoryNow/saveMemoryWindowNow | 会话读+记忆写+模型 / 补齐 | 核对所有者与聊天关联；统计新增、更新、合并、链接和档案结果，拒绝从别的聊天提取。 |
| 66 | `memory.chat.pruneMissing`<br>`memoryChatPruneMissingApi`<br>public-api:548 | `{ ownerKey: string }` → `{ removedChatIds: string[]; removedCandidateIds: string[] }` | 会+候·失效清理 | 绑定删+候选删 / 补齐 | 只清除确认已不存在的关联和候选；返回两组删除 ID，聊天读取异常不得视作不存在。 |
| 67 | `memory.chat.list`<br>`memoryChatListApi`<br>public-api:549 | `{ ownerKey: string }` → `MemoryChatListing` | 会+库+会话统计 | 会话读 / 补齐 | 同时提供存活聊天及 missingChatIds；消息数、当前聊天、输入输出 token 和时间格式对照。 |
| 68 | `memory.shared.list`<br>`memorySharedListApi`<br>public-api:586 | `EmptyParams` → `StoreRecord[]` | 库.memorySpaceListFlow | 库读 / 补齐 | 只列真实共享库，不能混入角色私有空间；时间元数据不足时不合成时间戳。 |
| 69 | `memory.shared.create`<br>`memorySharedCreateApi`<br>public-api:587 | `{ name: string }` → `StoreRecord` | 库.createMemorySpace | 库写 / 补齐 | 校验共享名称与归属；新库可回读且不切换默认个人空间。 |
| 70 | `memory.shared.rename`<br>`memorySharedRenameApi`<br>public-api:588 | `{ id: string; name: string }` → `StoreRecord` | 库.updateMemorySpace | 库写 / 补齐 | 重名拒绝；改名不换共享 ID，不影响既有挂载和记录。 |
| 71 | `memory.shared.delete`<br>`memorySharedDeleteApi`<br>public-api:589 | `IdParams` → `{ sharedId: string; deleted: boolean; cleanedCharacters: number }` | 库.deleteMemorySpace+路+卡 | 库删+卡写 / 补齐 | 清理共享主绑定与挂载，主库回角色自有；同卡多处引用只计一次，不误删另一命名空间。 |
| 72 | `memory.mount`<br>`memoryMountApi`<br>public-api:590 | `{ characterId: string; sharedId: string; readable: boolean; writable: boolean }` → `{ characterId: string; sharedId: string; mount: { sharedMemoryId: string; readable: boolean; writable: boolean }; mounted: boolean }` | 路+卡·多挂载 | 挂载写 / 补齐 | 校验两端存在和各自权限，按 sharedId 替换同一条挂载；只读挂载拒绝写，不能覆盖主绑定。 |
| 73 | `memory.unmount`<br>`memoryUnmountApi`<br>public-api:591 | `{ characterId: string; sharedId: string }` → `{ characterId: string; sharedId: string; unmounted: boolean }` | 路+卡·多挂载 | 挂载写 / 补齐 | 移除指定共享挂载并核验 unmounted=true；其他挂载、主库和原共享数据不变。 |
| 74 | `memory.user.read`<br>`memoryUserReadApi`<br>public-api:592 | `OwnerParams` → `{ ownerKey: string; content: string }` | 档.load/toUserMarkdown | 档案读 / 补齐 | 按 owner 读文档；空正文与无权限分开，确认 Markdown 及换行往返，不切换到全局档案。 |
| 75 | `memory.user.write`<br>`memoryUserWriteApi`<br>public-api:593 | `OwnerParams & { content: string }` → `{ ownerKey: string; contentLength: number; updated: boolean }` | 档.save | 档案写 / 补齐 | 输入全文按参考编码核对 contentLength 与 updated；锁定文档、并发修改和非 BMP 字符分别验证。 |
| 76 | `memory.user.path`<br>`memoryUserPathApi`<br>public-api:594 | `OwnerParams` → `{ ownerKey: string; path: string }` | 档·受控文档映射 | 档案路径 / 封存 | 二代要求可用路径；仅在隔离资源协议能兑现时考虑开放，不能暴露私有绝对路径或返回虚构文件。 |
| 77 | `memory.resolveOwner`<br>`memoryResolveOwnerApi`<br>public-api:595 | `{ characterId: string }` → `{ kind: "CHARACTER" \| "SHARED"; id: string }` | 路+卡+库 | 库读 / 补齐 | 私有主库返回 CHARACTER、共享主库返回 SHARED 及稳定 ID；无效绑定必须失败，附加挂载不等于主库。 |
| 78 | `memory.settings.read`<br>`memorySettingsReadApi`<br>public-api:596 | `OwnerParams` → `MemorySettingsRecord` | 配+库+嵌入模型配置 | 敏感配置 / 封存 | 完整记录含云端密钥；不得向插件交付或用空字符串伪装，核对所有者范围与可分离字段。 |
| 79 | `memory.settings.write`<br>`memorySettingsWriteApi`<br>public-api:597 | `OwnerParams & { settings: MemorySettingsRecord }` → `MemorySettingsRecord` | 配+库+调度 | 敏感配置 / 封存 | 禁止批量覆盖全局凭据、端点或其他库调度；安全契约和跨配置原子性确定前不实现。 |
| 80 | `memory.searchConfig.read`<br>`memorySearchConfigReadApi`<br>public-api:598 | `OwnerParams` → `MemorySearchConfigRecord` | 配.load | 搜索配置读 / 补齐 | 按库返回真实评分模式和全部权重；两个库配置不同，不能共用一次全局读取。 |
| 81 | `memory.searchConfig.write`<br>`memorySearchConfigWriteApi`<br>public-api:599 | `OwnerParams & { config: MemorySearchConfigRecord }` → `MemorySearchConfigRecord` | 配.save | 搜索配置写 / 补齐 | 验证枚举、数值范围及持久化；失败保持上一版，成功重读且仅改变目标库检索。 |
| 82 | `memory.graph`<br>`memoryGraphApi`<br>public-api:600 | `OwnerParams & MemoryPageOptions` → `{ ownerKey: string; graph: MemoryGraphRecord; total: number; items: MemoryRecord[] }` | 忆.getGraphForMemories | 记忆读 / 补齐 | 对照页面内节点和内部边，参考查询最多取 1000 条链接；空页无边，total 不等于当前页长度。 |
| 83 | `memory.links`<br>`memoryLinksApi`<br>public-api:601 | `OwnerParams & { linkId?: string; sourceTitle?: string; targetTitle?: string; linkType?: string; limit: number }` → `{ links: MemoryLinkView[] }` | 忆.queryMemoryLinks | 记忆读 / 映射 | 按 linkId、源目标标题、类型、limit 组合过滤，输出双端标题；错误库不能命中相同 ID。 |
| 84 | `memory.list`<br>`memoryListApi`<br>public-api:602 | `OwnerParams & MemoryPageOptions` → `{ ownerKey: string; items: MemoryRecord[]; total: number }` | 忆.getAllMemories/getMemoriesByFolderPath | 记忆读 / 补齐 | 按真实稳定顺序分页，核对游标、偏移、目录和 ID/标题筛选；末页与空库的 total 分别检查。 |
| 85 | `memory.search`<br>`memorySearchApi`<br>public-api:603 | `OwnerParams & { query: string }` → `{ ownerKey: string; query: string; items: MemoryRecord[] }` | 忆.searchMemories | 记忆读 / 映射 | 对照普通查询默认检索参数、排序与无结果；保持 ownerKey 和原 query，不以高级搜索对象替代。 |
| 86 | `memory.get`<br>`memoryGetApi`<br>public-api:604 | `OwnerParams & { title: string }` → `{ ownerKey: string; item: MemoryRecord }` | 忆.findMemoriesByTitle | 记忆读 / 映射 | 按库精确标题查唯一实体；无记录或有歧义时不能任选首项，保留文档和标签属性。 |
| 87 | `memory.create`<br>`memoryCreateApi`<br>public-api:605 | `OwnerParams & { values: MemoryCreate }` → `{ ownerKey: string; item: MemoryRecord; created: boolean }` | 忆.createMemory/saveMemory | 记忆写 / 补齐 | 验证标题正文及属性，生成独立 ID/UUID；去重标签，核对默认权重和 created 回执。 |
| 88 | `memory.update`<br>`memoryUpdateApi`<br>public-api:606 | `OwnerParams & { originalTitle: string; expectedId?: string; changes: MemoryChanges }` → `{ ownerKey: string; item: MemoryRecord; updated: boolean }` | 忆.updateMemory | 记忆写 / 补齐 | 用 originalTitle 锁定原记录，expectedId 不符拒绝；不传 tags 保留，显式空数组才清空。 |
| 89 | `memory.delete`<br>`memoryDeleteApi`<br>public-api:607 | `OwnerParams & { id: string }` → `{ ownerKey: string; id: string; deleted: boolean }` | 忆.deleteMemory | 记忆删 / 映射 | 精确 owner+ID；检查关联边、索引、删除回执，另一个库相同标题保持不变。 |
| 90 | `memory.move`<br>`memoryMoveApi`<br>public-api:608 | `OwnerParams & { ids: string[]; folderPath: string }` → `{ ownerKey: string; ids: string[]; folder: string; moved: number }` | 忆.moveMemoriesToFolder | 记忆写 / 补齐 | 去重 ids 并保序，校验目标目录；回读 folder 和 moved，部分失败不按请求长度报成功。 |
| 91 | `memory.link.create`<br>`memoryLinkCreateApi`<br>public-api:609 | `OwnerParams & { sourceTitle: string; targetTitle: string; linkType: string; weight: number; description: string }` → `{ ownerKey: string; link: LinkRecord }` | 忆.linkMemories | 链接写 / 映射 | 源目标标题均须在同库唯一；拒绝自环，核对权重、描述与 type_ 字段。 |
| 92 | `memory.link.update`<br>`memoryLinkUpdateApi`<br>public-api:610 | `OwnerParams & { linkId: string; changes: { linkType?: string; weight?: number; description?: string } }` → `{ ownerKey: string; link: LinkRecord }` | 忆.findLinkById/updateLink | 链接写 / 映射 | 只改提交的属性；保留双端 ID，linkType 转 type_，验证权重 0、1 和越界。 |
| 93 | `memory.link.delete`<br>`memoryLinkDeleteApi`<br>public-api:611 | `OwnerParams & { linkId: string }` → `{ ownerKey: string; linkId: string; deleted: boolean }` | 忆.deleteLink | 链接删 / 映射 | 按库与 linkId 删除；源目标记忆不变，图查询不再含被删边。 |
| 94 | `memory.export`<br>`memoryExportApi`<br>public-api:612 | `OwnerParams` → `{ ownerKey: string; content: string }` | 忆.exportMemoriesToJson | 记忆外发 / 补齐 | 按二代便携备份转换标签、属性、关系和文档引用；单库往返且不外发其他库或私有路径。 |
| 95 | `memory.import`<br>`memoryImportApi`<br>public-api:613 | `OwnerParams & { content: string; strategy: MemoryImportStrategy }` → `{ ownerKey: string; result: MemoryImportResult }` | 忆.importMemoriesFromJson | 记忆恢复 / 补齐 | 预校验文档和关联，分别核对 SKIP、UPDATE、CREATE_NEW 的新增/更新/跳过/新边计数与 ID 重映射。 |

## 交付顺序与验收门槛

1. **只读映射先在隔离夹具比对。** Worldbook 的 `character.list`、QQ 和微信的可选角色/组目录、Waifu 的 `binding.find`、`activePrompt.get`、`character.get`、`group.get`。比较结构、空值、错误、顺序和持久化前后状态；目录方法返回完整对象，不能因首批消费者只用少数字段就忽略隐私授权或声称整版兼容。
2. **会话及展示。** 覆盖无绑定、显式模型、角色和组、同名与改名、草稿提交及撤销；`display` 返回身份、参与者和开场消息，`execution` 另需真实历史策略、参与者资料、模型、TTS、工具和资源。九个宿主方法单独验证来源，不进公开表。
3. **写入及备份。** 对照操作日志与提交后的原生 UI；跨卡、组、标签、聊天、资源的变更要可中止且可审计。导入导出先用合成数据做双向转换，不修改现有用户数据。
4. **轮次与记忆。** Voice Call 要求 `chat.presentation`、`avatar.default` 和 `chat.groupTurn`。轮次状态为 `running/completed/cancelled/not_group/failed`，结果含真正提交的回复、参与者、头像、语音 ID 和可空错误；取消时等待旧执行释放，按同包同聊保留最近结束项。插件失去资格时只撤销插件租约和归属任务，不停止原生角色服务。记忆先验证所有者与授权，再验收检索、写入、候选、重建和导入导出。
5. **最后按原包联调和确定版本。** 固定参考样本：Voice Call 最低 `0.2.12`，Waifu、Worldbook 最低 `0.1.0`，QQ、微信可选最低 `0.1.0`。最低版本不是可任意宣称的兼容版本；必须取得对应版本的完整契约和验证证据。若安全边界与既有版本不兼容，继续保持未注册，不引入新协议或绕过版本校验。该顺序不是本阶段授权范围。
