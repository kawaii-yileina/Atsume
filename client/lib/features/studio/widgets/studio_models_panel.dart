import 'dart:async';

import 'package:material_ui/material_ui.dart';

import '../../../design/tokens.dart';
import '../controller/studio_controller.dart';
import '../model/studio_models.dart';
import 'studio_common.dart';

/// 模型与凭据：AI 能不能用、每个角色用什么模型、需要登录的源怎么存 Cookie。
class StudioModelsSection extends StatelessWidget {
  const StudioModelsSection({super.key, required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StudioSectionHeader(
          title: '模型与凭据',
          subtitle: '生成、审核和评估脚本都要用模型。凭据只保存在本机，加密存储。',
          trailing: <Widget>[
            OutlinedButton(
              onPressed: () => unawaited(controller.reloadLlmConfigs()),
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.ink,
                side: BorderSide(color: colors.hairline),
                shape: const RoundedRectangleBorder(
                  borderRadius: AtsumeRadii.md,
                ),
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 10,
                ),
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: const Text('刷新'),
            ),
          ],
        ),
        const SizedBox(height: 18),
        if (controller.llmPhase == StudioPhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 30),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (controller.llmPhase == StudioPhase.failed)
          StudioEmptyState(
            title: '模型配置读取失败',
            message: controller.llmError ?? '本地服务没有返回模型配置。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(controller.reloadLlmConfigs()),
                child: const Text('重试'),
              ),
            ],
          )
        else ...<Widget>[
          if (!controller.aiAvailable)
            StudioCallout(
              title: '模型还没配置好',
              message:
                  '填写一组兼容 OpenAI 接口的配置就能开始接入。'
                  '可以先把同一套配置应用到全部角色，之后再单独调整。',
              actionLabel: '填写配置',
              onAction: () =>
                  unawaited(_openUnifiedDialog(context, controller)),
            )
          else
            StudioCallout(
              title: '模型已配置',
              message:
                  '接入和修复任务会使用下面的模型。'
                  '生成、审核和质量用同一模型时，结论更容易保持一致。',
              actionLabel: '统一配置',
              onAction: () =>
                  unawaited(_openUnifiedDialog(context, controller)),
            ),
          const SizedBox(height: 18),
          Row(
            children: <Widget>[
              Text('角色', style: textTheme.labelSmall),
              const Spacer(),
              TextButton(
                onPressed: () =>
                    unawaited(_openUnifiedDialog(context, controller)),
                style: TextButton.styleFrom(
                  foregroundColor: colors.accent,
                  minimumSize: Size.zero,
                  tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                ),
                child: const Text('用同一套配置应用到全部角色'),
              ),
            ],
          ),
          Container(height: 1, color: colors.ink),
          for (final config in controller.llmConfigs)
            _LlmRoleRow(config: config, controller: controller),
          const SizedBox(height: 34),
          _CredentialBlock(controller: controller),
        ],
      ],
    );
  }
}

class _LlmRoleRow extends StatefulWidget {
  const _LlmRoleRow({required this.config, required this.controller});

  final LlmRoleConfig config;
  final StudioController controller;

  @override
  State<_LlmRoleRow> createState() => _LlmRoleRowState();
}

class _LlmRoleRowState extends State<_LlmRoleRow> {
  bool _hovered = false;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;
    final config = widget.config;

    return MouseRegion(
      onEnter: (_) => setState(() => _hovered = true),
      onExit: (_) => setState(() => _hovered = false),
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 12),
        decoration: BoxDecoration(
          border: Border(bottom: BorderSide(color: colors.hairline)),
        ),
        child: Row(
          children: <Widget>[
            SizedBox(
              width: 140,
              child: Text(
                config.roleText,
                style: textTheme.bodyMedium?.copyWith(fontSize: 13),
              ),
            ),
            SizedBox(
              width: 110,
              child: Text(
                config.enabled ? '已启用' : '未启用',
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 11.5,
                  color: config.enabled ? colors.accent : colors.muted,
                ),
              ),
            ),
            Expanded(
              flex: 2,
              child: Text(
                config.baseUrl.isEmpty || config.model.isEmpty
                    ? '未配置模型'
                    : config.model,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.bodySmall?.copyWith(
                  fontSize: 12,
                  fontFamily: AtsumeFonts.mono,
                  color: config.baseUrl.isEmpty || config.model.isEmpty
                      ? colors.muted
                      : colors.ink,
                ),
              ),
            ),
            Expanded(
              flex: 2,
              child: Text(
                config.baseUrl.isEmpty ? '未配置地址' : config.baseUrl,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.labelSmall?.copyWith(
                  fontSize: 10.5,
                  color: colors.muted,
                ),
              ),
            ),
            SizedBox(
              width: 92,
              child: Text(
                config.apiKeyMasked.isEmpty
                    ? 'API Key 未配置'
                    : config.apiKeyMasked,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: textTheme.labelSmall?.copyWith(
                  fontSize: 10,
                  color: colors.muted,
                ),
              ),
            ),
            SizedBox(
              width: 78,
              child: Text(
                config.sourceLabel,
                style: textTheme.labelSmall?.copyWith(
                  fontSize: 10,
                  color: colors.muted,
                ),
              ),
            ),
            TextButton(
              onPressed: () => unawaited(
                _openSingleDialog(context, widget.controller, config),
              ),
              style: TextButton.styleFrom(
                foregroundColor: _hovered ? colors.accent : colors.muted,
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                padding: const EdgeInsets.symmetric(horizontal: 8),
              ),
              child: const Text('编辑', style: TextStyle(fontSize: 12)),
            ),
          ],
        ),
      ),
    );
  }
}

class _CredentialBlock extends StatelessWidget {
  const _CredentialBlock({required this.controller});

  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: <Widget>[
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    '登录凭据',
                    style: textTheme.displaySmall?.copyWith(
                      fontSize: 16,
                      height: 1.3,
                    ),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    '需要登录才能看的源（例如 Pixiv）在这里保存 Cookie。'
                    '凭据按站点保存，只在本机加密和解密。',
                    style: textTheme.bodySmall?.copyWith(fontSize: 12),
                  ),
                ],
              ),
            ),
            OutlinedButton(
              onPressed: () =>
                  unawaited(_openCredentialDialog(context, controller)),
              style: OutlinedButton.styleFrom(
                foregroundColor: colors.ink,
                side: BorderSide(color: colors.hairline),
                shape: const RoundedRectangleBorder(
                  borderRadius: AtsumeRadii.md,
                ),
                padding: const EdgeInsets.symmetric(
                  horizontal: 14,
                  vertical: 10,
                ),
                minimumSize: Size.zero,
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              child: const Text('添加凭据'),
            ),
          ],
        ),
        const SizedBox(height: 14),
        if (controller.credentialPhase == StudioPhase.loading)
          const Padding(
            padding: EdgeInsets.only(top: 16),
            child: Center(child: CircularProgressIndicator(strokeWidth: 1.6)),
          )
        else if (controller.credentialPhase == StudioPhase.failed)
          StudioEmptyState(
            title: '凭据列表读取失败',
            message: controller.credentialError ?? '本地服务没有返回凭据列表。',
            actions: <Widget>[
              OutlinedButton(
                onPressed: () => unawaited(controller.reloadCredentials()),
                child: const Text('重试'),
              ),
            ],
          )
        else if (controller.credentialHosts.isEmpty)
          Text(
            '还没有保存任何凭据。不需要登录的源可以正常使用。',
            style: textTheme.bodySmall?.copyWith(fontSize: 12),
          )
        else
          Container(
            decoration: BoxDecoration(
              border: Border(top: BorderSide(color: colors.ink)),
            ),
            child: Column(
              children: <Widget>[
                for (final host in controller.credentialHosts)
                  _CredentialRow(host: host, controller: controller),
              ],
            ),
          ),
      ],
    );
  }
}

class _CredentialRow extends StatelessWidget {
  const _CredentialRow({required this.host, required this.controller});

  final String host;
  final StudioController controller;

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return Container(
      padding: const EdgeInsets.symmetric(vertical: 10),
      decoration: BoxDecoration(
        border: Border(bottom: BorderSide(color: colors.hairline)),
      ),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Text(
              host,
              style: textTheme.bodyMedium?.copyWith(
                fontSize: 13,
                fontFamily: AtsumeFonts.mono,
              ),
            ),
          ),
          Text(
            '已保存',
            style: textTheme.labelSmall?.copyWith(
              fontSize: 10,
              color: colors.accent,
            ),
          ),
          const SizedBox(width: 12),
          IconButton(
            onPressed: () async {
              final confirmed = await confirmStudioAction(
                context,
                title: '删除 $host 的凭据？',
                message: '删除后，需要登录的源会重新要求提供 Cookie。',
                confirmLabel: '删除',
                danger: true,
              );
              if (!confirmed || !context.mounted) {
                return;
              }
              try {
                await controller.deleteCredential(host);
                if (context.mounted) {
                  showStudioMessage(context, '凭据已删除。');
                }
              } catch (error) {
                if (context.mounted) {
                  showStudioMessage(context, '删除失败：$error', error: true);
                }
              }
            },
            tooltip: '删除凭据',
            icon: Icon(Icons.delete_outline, size: 17, color: colors.muted),
            style: IconButton.styleFrom(
              shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.sm),
            ),
          ),
        ],
      ),
    );
  }
}

/// 统一配置：一套参数写入勾选的角色。
Future<void> _openUnifiedDialog(
  BuildContext context,
  StudioController controller,
) async {
  final result = await showDialog<_LlmFormResult>(
    context: context,
    builder: (dialogContext) => _LlmConfigDialog(
      title: '统一配置模型',
      configs: controller.llmConfigs,
      allowRoleSelection: true,
      initial: controller.llmConfigs.isEmpty
          ? null
          : controller.llmConfigs.first,
    ),
  );
  if (result == null || !context.mounted) {
    return;
  }
  try {
    await controller.saveLlmConfigs(
      roles: result.roles,
      baseUrl: result.baseUrl,
      model: result.model,
      apiKey: result.apiKey,
      temperature: result.temperature,
      maxTokens: result.maxTokens,
      timeoutSeconds: result.timeoutSeconds,
      enabled: result.enabled,
    );
    if (context.mounted) {
      showStudioMessage(context, '已保存到 ${result.roles.length} 个角色。');
    }
  } catch (error) {
    if (context.mounted) {
      showStudioMessage(context, '保存失败：$error', error: true);
    }
  }
}

Future<void> _openSingleDialog(
  BuildContext context,
  StudioController controller,
  LlmRoleConfig config,
) async {
  final result = await showDialog<_LlmFormResult>(
    context: context,
    builder: (dialogContext) => _LlmConfigDialog(
      title: '编辑「${config.roleText}」',
      configs: <LlmRoleConfig>[config],
      allowRoleSelection: false,
      initial: config,
    ),
  );
  if (result == null || !context.mounted) {
    return;
  }
  try {
    await controller.saveLlmConfigs(
      roles: result.roles,
      baseUrl: result.baseUrl,
      model: result.model,
      apiKey: result.apiKey,
      temperature: result.temperature,
      maxTokens: result.maxTokens,
      timeoutSeconds: result.timeoutSeconds,
      enabled: result.enabled,
    );
    if (context.mounted) {
      showStudioMessage(context, '配置已保存并立即生效。');
    }
  } catch (error) {
    if (context.mounted) {
      showStudioMessage(context, '保存失败：$error', error: true);
    }
  }
}

class _LlmFormResult {
  const _LlmFormResult({
    required this.roles,
    required this.baseUrl,
    required this.model,
    required this.apiKey,
    required this.temperature,
    required this.maxTokens,
    required this.timeoutSeconds,
    required this.enabled,
  });

  final List<String> roles;
  final String baseUrl;
  final String model;
  final String apiKey;
  final double temperature;
  final int maxTokens;
  final int timeoutSeconds;
  final bool enabled;
}

class _LlmConfigDialog extends StatefulWidget {
  const _LlmConfigDialog({
    required this.title,
    required this.configs,
    required this.allowRoleSelection,
    required this.initial,
  });

  final String title;
  final List<LlmRoleConfig> configs;
  final bool allowRoleSelection;
  final LlmRoleConfig? initial;

  @override
  State<_LlmConfigDialog> createState() => _LlmConfigDialogState();
}

class _LlmConfigDialogState extends State<_LlmConfigDialog> {
  late final TextEditingController _baseUrl;
  late final TextEditingController _model;
  late final TextEditingController _apiKey;
  late final TextEditingController _temperature;
  late final TextEditingController _maxTokens;
  late final TextEditingController _timeout;
  final Set<String> _roles = <String>{};
  bool _enabled = true;
  String? _error;

  @override
  void initState() {
    super.initState();
    final initial = widget.initial;
    _baseUrl = TextEditingController(text: initial?.baseUrl ?? '');
    _model = TextEditingController(text: initial?.model ?? '');
    _apiKey = TextEditingController();
    _temperature = TextEditingController(
      text: (initial?.temperature ?? 0.2).toString(),
    );
    _maxTokens = TextEditingController(text: '${initial?.maxTokens ?? 4096}');
    _timeout = TextEditingController(text: '${initial?.timeoutSeconds ?? 120}');
    _enabled = initial?.enabled ?? true;
    if (widget.allowRoleSelection) {
      _roles.addAll(widget.configs.map((config) => config.role));
    } else if (widget.configs.isNotEmpty) {
      _roles.add(widget.configs.first.role);
    }
  }

  @override
  void dispose() {
    _baseUrl.dispose();
    _model.dispose();
    _apiKey.dispose();
    _temperature.dispose();
    _maxTokens.dispose();
    _timeout.dispose();
    super.dispose();
  }

  void _submit() {
    final baseUrl = _baseUrl.text.trim();
    final model = _model.text.trim();
    if (_roles.isEmpty) {
      setState(() => _error = '至少选择一个角色。');
      return;
    }
    if (baseUrl.isEmpty || !baseUrl.startsWith('http')) {
      setState(() => _error = '地址要完整，以 http:// 或 https:// 开头。');
      return;
    }
    if (model.isEmpty) {
      setState(() => _error = '模型名不能为空。');
      return;
    }
    final selectedConfigs = widget.configs
        .where((config) => _roles.contains(config.role))
        .toList();
    final anyKeySaved = selectedConfigs.any(
      (config) =>
          config.apiKeyMasked.isNotEmpty && config.apiKeyMasked != '未配置',
    );
    if (_apiKey.text.trim().isEmpty && !anyKeySaved) {
      setState(() => _error = '第一次配置需要填写 API Key。');
      return;
    }
    final temperature = double.tryParse(_temperature.text.trim());
    final maxTokens = int.tryParse(_maxTokens.text.trim());
    final timeout = int.tryParse(_timeout.text.trim());
    if (temperature == null || temperature < 0 || temperature > 2) {
      setState(() => _error = '温度需要在 0 到 2 之间。');
      return;
    }
    if (maxTokens == null || maxTokens < 1) {
      setState(() => _error = '最大 token 需要是正整数。');
      return;
    }
    if (timeout == null || timeout < 1 || timeout > 600) {
      setState(() => _error = '超时需要在 1 到 600 秒之间。');
      return;
    }
    Navigator.of(context).pop(
      _LlmFormResult(
        roles: _roles.toList(),
        baseUrl: baseUrl,
        model: model,
        apiKey: _apiKey.text.trim(),
        temperature: temperature,
        maxTokens: maxTokens,
        timeoutSeconds: timeout,
        enabled: _enabled,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      titlePadding: const EdgeInsets.fromLTRB(24, 22, 24, 0),
      contentPadding: const EdgeInsets.fromLTRB(24, 14, 24, 4),
      actionsPadding: const EdgeInsets.fromLTRB(24, 0, 24, 20),
      title: Text(widget.title),
      content: SizedBox(
        width: 480,
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              if (widget.allowRoleSelection) ...<Widget>[
                Text('应用范围', style: textTheme.labelSmall),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: <Widget>[
                    for (final config in widget.configs)
                      FilterChip(
                        label: Text(config.roleText),
                        selected: _roles.contains(config.role),
                        onSelected: (selected) => setState(() {
                          if (selected) {
                            _roles.add(config.role);
                          } else {
                            _roles.remove(config.role);
                          }
                        }),
                        shape: const RoundedRectangleBorder(
                          borderRadius: AtsumeRadii.pill,
                        ),
                        side: BorderSide(color: colors.hairline),
                        selectedColor: colors.accent.withValues(alpha: 0.12),
                        checkmarkColor: colors.accent,
                        labelStyle: textTheme.bodySmall?.copyWith(fontSize: 12),
                      ),
                  ],
                ),
                const SizedBox(height: 16),
              ],
              _field(
                label: '接口地址',
                controller: _baseUrl,
                hint: 'https://open.bigmodel.cn/api/paas/v4',
              ),
              _field(label: '模型名', controller: _model, hint: 'glm-4-flash'),
              _field(
                label: 'API Key',
                controller: _apiKey,
                hint: widget.initial?.apiKeyMasked.isNotEmpty == true
                    ? '已保存 ${widget.initial!.apiKeyMasked}，留空表示不改'
                    : '粘贴 API Key',
                obscure: true,
              ),
              Row(
                children: <Widget>[
                  Expanded(
                    child: _field(
                      label: '温度',
                      controller: _temperature,
                      hint: '0.2',
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: _field(
                      label: '最大 token',
                      controller: _maxTokens,
                      hint: '4096',
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: _field(
                      label: '超时（秒）',
                      controller: _timeout,
                      hint: '120',
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 8),
              SwitchListTile.adaptive(
                value: _enabled,
                onChanged: (value) => setState(() => _enabled = value),
                contentPadding: EdgeInsets.zero,
                title: Text('启用这个配置', style: textTheme.bodyMedium),
                subtitle: Text(
                  '关闭后对应角色不可用，不影响其他角色。',
                  style: textTheme.bodySmall,
                ),
                activeTrackColor: colors.accent,
              ),
              if (_error != null) ...<Widget>[
                const SizedBox(height: 6),
                Text(
                  _error!,
                  style: textTheme.bodySmall?.copyWith(color: colors.danger),
                ),
              ],
            ],
          ),
        ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('取消'),
        ),
        FilledButton(
          onPressed: _submit,
          style: FilledButton.styleFrom(
            backgroundColor: colors.accent,
            foregroundColor: colors.onAccent,
            shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
          ),
          child: const Text('保存并生效'),
        ),
      ],
    );
  }

  Widget _field({
    required String label,
    required TextEditingController controller,
    required String hint,
    bool obscure = false,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(label, style: Theme.of(context).textTheme.labelSmall),
          const SizedBox(height: 5),
          TextField(
            controller: controller,
            obscureText: obscure,
            style: Theme.of(context).textTheme.bodyMedium,
            decoration: InputDecoration(
              hintText: hint,
              contentPadding: const EdgeInsets.symmetric(
                horizontal: 12,
                vertical: 12,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// 添加登录凭据。
Future<void> _openCredentialDialog(
  BuildContext context,
  StudioController controller,
) async {
  final result = await showDialog<_CredentialFormResult>(
    context: context,
    builder: (dialogContext) => const _CredentialDialog(),
  );
  if (result == null || !context.mounted) {
    return;
  }
  try {
    await controller.saveCredential(
      host: result.host,
      scriptName: result.scriptName,
      credential: result.credential,
    );
    if (context.mounted) {
      showStudioMessage(context, '凭据已加密保存。');
    }
  } catch (error) {
    if (context.mounted) {
      showStudioMessage(context, '保存失败：$error', error: true);
    }
  }
}

class _CredentialFormResult {
  const _CredentialFormResult({
    required this.host,
    required this.scriptName,
    required this.credential,
  });

  final String host;
  final String scriptName;
  final String credential;
}

class _CredentialDialog extends StatefulWidget {
  const _CredentialDialog();

  @override
  State<_CredentialDialog> createState() => _CredentialDialogState();
}

class _CredentialDialogState extends State<_CredentialDialog> {
  final TextEditingController _host = TextEditingController();
  final TextEditingController _scriptName = TextEditingController();
  final TextEditingController _credential = TextEditingController();
  String? _error;

  @override
  void dispose() {
    _host.dispose();
    _scriptName.dispose();
    _credential.dispose();
    super.dispose();
  }

  void _submit() {
    final host = _host.text.trim();
    final credential = _credential.text.trim();
    if (host.isEmpty || host.contains('/')) {
      setState(() => _error = '主机只填域名，例如 www.pixiv.net。');
      return;
    }
    if (credential.isEmpty) {
      setState(() => _error = '凭据不能为空。');
      return;
    }
    Navigator.of(context).pop(
      _CredentialFormResult(
        host: host,
        scriptName: _scriptName.text.trim(),
        credential: credential,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final colors = Theme.of(context).extension<AtsumeColors>()!;
    final textTheme = Theme.of(context).textTheme;

    return AlertDialog(
      backgroundColor: colors.panel,
      shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.lg),
      title: const Text('添加登录凭据'),
      content: SizedBox(
        width: 440,
        child: SingleChildScrollView(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                '凭据用于需要登录的源。以 Pixiv 为例，从浏览器复制完整 Cookie 粘贴到下面。',
                style: textTheme.bodySmall,
              ),
              const SizedBox(height: 16),
              _field(label: '站点主机', controller: _host, hint: 'www.pixiv.net'),
              _field(
                label: '关联脚本名（可选）',
                controller: _scriptName,
                hint: 'pixiv',
              ),
              _field(
                label: 'Cookie / 凭据',
                controller: _credential,
                hint: '粘贴完整 Cookie',
                maxLines: 4,
              ),
              if (_error != null) ...<Widget>[
                const SizedBox(height: 4),
                Text(
                  _error!,
                  style: textTheme.bodySmall?.copyWith(color: colors.danger),
                ),
              ],
            ],
          ),
        ),
      ),
      actions: <Widget>[
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('取消'),
        ),
        FilledButton(
          onPressed: _submit,
          style: FilledButton.styleFrom(
            backgroundColor: colors.accent,
            foregroundColor: colors.onAccent,
            shape: const RoundedRectangleBorder(borderRadius: AtsumeRadii.md),
          ),
          child: const Text('保存凭据'),
        ),
      ],
    );
  }

  Widget _field({
    required String label,
    required TextEditingController controller,
    required String hint,
    int maxLines = 1,
  }) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(label, style: Theme.of(context).textTheme.labelSmall),
          const SizedBox(height: 5),
          TextField(
            controller: controller,
            maxLines: maxLines,
            minLines: maxLines > 1 ? 3 : 1,
            style: Theme.of(context).textTheme.bodyMedium,
            decoration: InputDecoration(
              hintText: hint,
              contentPadding: const EdgeInsets.symmetric(
                horizontal: 12,
                vertical: 12,
              ),
            ),
          ),
        ],
      ),
    );
  }
}
