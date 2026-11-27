import 'package:atsume/features/catalog/data/catalog_repository.dart';
import 'package:atsume/features/catalog/model/work_models.dart';

/// 测试用仓库：所有网络行为换成固定数据。
class FakeCatalogRepository implements CatalogRepository {
  FakeCatalogRepository({
    this.items = const <WorkItem>[],
    this.total = 0,
    this.sources = const <CatalogSource>[],
    this.hot = const <String>[],
    this.detail,
    this.probes = const <SourceProbe>[],
    this.searchError,
    this.sourceWarnings = const <SearchSourceHealth>[],
    this.detailError,
    this.probeError,
    this.commentPage,
    this.commentPages = const <AnimeCommentPage>[],
    this.commentsError,
    this.characters = const <AnimeCharacter>[],
    this.charactersError,
  });

  List<WorkItem> items;
  int total;
  List<CatalogSource> sources;
  List<String> hot;
  WorkDetail? detail;
  List<SourceProbe> probes;
  CatalogException? searchError;
  List<SearchSourceHealth> sourceWarnings;
  CatalogException? detailError;
  CatalogException? probeError;
  AnimeCommentPage? commentPage;
  List<AnimeCommentPage> commentPages;
  CatalogException? commentsError;
  List<AnimeCharacter> characters;
  CatalogException? charactersError;

  int commentCalls = 0;
  int characterCalls = 0;
  int? lastCommentOffset;
  int? lastCommentLimit;

  int searchCalls = 0;
  int detailCalls = 0;
  int startVerificationCalls = 0;
  String? lastKeyword;
  WorkType? lastType;
  int? lastCurrent;
  Set<String>? lastSources;
  List<String>? lastTagsInclude;
  String? lastVerificationSource;
  String? lastVerificationUrl;
  String? lastProbeDetailUrl;
  CaptchaSession? verificationSession;
  CatalogException? verificationError;

  @override
  Future<WorkSearchPage> search({
    required String keyword,
    required WorkType type,
    int current = 1,
    int pageSize = 20,
    Set<String> sources = const <String>{},
    List<String> tagsInclude = const <String>[],
  }) async {
    searchCalls++;
    lastKeyword = keyword;
    lastType = type;
    lastCurrent = current;
    lastSources = sources;
    lastTagsInclude = tagsInclude;
    if (searchError != null) {
      throw searchError!;
    }
    return WorkSearchPage(
      items: items,
      total: total,
      current: current,
      pageSize: pageSize,
      sourceWarnings: sourceWarnings,
    );
  }

  @override
  Future<List<CatalogSource>> listSources(WorkType type) async => sources;

  @override
  Future<WorkDetail> loadDetail({
    required String url,
    required String title,
    WorkType type = WorkType.anime,
  }) async {
    detailCalls++;
    if (detailError != null) {
      throw detailError!;
    }
    return detail ??
        WorkDetail(
          summary: WorkItem(
            contentType: type.value,
            title: title,
            detailUrl: url,
          ),
          units: const <WorkUnit>[],
          resources: const <WorkResource>[],
        );
  }

  @override
  Future<AnimeCommentPage> loadAnimeComments({
    required int subjectId,
    int offset = 0,
    int limit = 20,
  }) async {
    commentCalls++;
    lastCommentOffset = offset;
    lastCommentLimit = limit;
    if (commentsError != null) {
      throw commentsError!;
    }
    if (commentPages.isNotEmpty) {
      final index = (commentCalls - 1).clamp(0, commentPages.length - 1);
      return commentPages[index];
    }
    return commentPage ??
        const AnimeCommentPage(
          total: 0,
          offset: 0,
          limit: 20,
          hasMore: false,
          items: <AnimeComment>[],
        );
  }

  @override
  Future<List<AnimeCharacter>> loadAnimeCharacters(int subjectId) async {
    characterCalls++;
    if (charactersError != null) {
      throw charactersError!;
    }
    return characters;
  }

  @override
  String imageProxyUrl(String url) => url;

  @override
  Stream<SourceProbe> probeSources({
    required String title,
    required WorkType type,
    String? detailUrl,
  }) {
    lastProbeDetailUrl = detailUrl;
    if (probeError != null) {
      return Stream<SourceProbe>.error(probeError!);
    }
    return Stream<SourceProbe>.fromIterable(probes);
  }

  @override
  Future<CaptchaSession> startVerification({
    required String source,
    required String url,
  }) async {
    startVerificationCalls++;
    lastVerificationSource = source;
    lastVerificationUrl = url;
    if (verificationError != null) {
      throw verificationError!;
    }
    return verificationSession ??
        CaptchaSession(
          id: 'verify-1',
          source: source,
          url: url,
          status: 'PENDING',
          message: '请在浏览器窗口里完成验证。',
        );
  }

  @override
  Future<CaptchaSession> completeVerification(String id) async {
    return CaptchaSession(
      id: id,
      source: lastVerificationSource ?? '',
      url: lastVerificationUrl ?? '',
      status: 'VERIFIED',
      message: '验证通过。',
    );
  }

  @override
  Future<CaptchaSession> verificationStatus(String id) async {
    return CaptchaSession(
      id: id,
      source: lastVerificationSource ?? '',
      url: lastVerificationUrl ?? '',
      status: 'PENDING',
      message: '请在浏览器窗口里完成验证。',
    );
  }

  @override
  Future<void> cancelVerification(String id) async {}

  @override
  String mediaProxyUrl(String url, {String? refererHost, String? source}) {
    final query = <String, String>{
      'src': url,
      if (refererHost != null && refererHost.isNotEmpty) 'referer': refererHost,
      if (source != null && source.isNotEmpty) 'source': source,
    };
    return Uri(
      scheme: 'http',
      host: '127.0.0.1',
      port: 9,
      path: '/api/media/proxy',
      queryParameters: query,
    ).toString();
  }

  @override
  Future<List<String>> hotKeywords() async => hot;
}

WorkItem sampleWork({
  String title = '葬送的芙莉莲',
  String? originalTitle = '葬送のフリーレン',
  int? year = 2023,
  int? totalUnits = 28,
}) {
  return WorkItem(
    contentType: 'anime',
    title: title,
    originalTitle: originalTitle ?? '',
    year: year,
    totalUnits: totalUnits,
    detailUrl: 'https://example.test/detail/1',
    sourceName: '测试源',
    coverUrl: '',
  );
}

WorkDetail sampleDetail({
  List<WorkUnit> units = const <WorkUnit>[],
  List<WorkResource> resources = const <WorkResource>[],
}) {
  return WorkDetail(summary: sampleWork(), units: units, resources: resources);
}
