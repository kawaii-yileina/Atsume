import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:atsume/design/theme.dart';
import 'package:atsume/design/tokens.dart';
import 'package:atsume/features/catalog/data/catalog_repository.dart'
    show CatalogException;
import 'package:atsume/features/gallery/data/gallery_repository.dart';
import 'package:atsume/features/gallery/gallery_detail_page.dart';
import 'package:atsume/features/gallery/model/gallery_models.dart';
import 'package:atsume/features/favorites/data/favorite_repository.dart';

import 'fake_favorite_repository.dart';
import 'fake_gallery_repository.dart';

Future<void> _pumpDetail(
  WidgetTester tester,
  FakeGalleryRepository repository,
) async {
  tester.view.physicalSize = const Size(1600, 1000);
  tester.view.devicePixelRatio = 1;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);

  await tester.pumpWidget(
    ProviderScope(
      overrides: [
        galleryRepositoryProvider.overrideWithValue(repository),
        favoriteRepositoryProvider.overrideWithValue(FakeFavoriteRepository()),
      ],
      child: MaterialApp(
        theme: buildAtsumeTheme(AtsumePalette.light),
        home: GalleryDetailPage(entry: sampleGalleryEntry()),
      ),
    ),
  );
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('详情展示图片序号、总数与原页操作', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(detail: sampleGalleryDetail(images: 3)),
    );

    expect(find.text('示例图集'), findsAtLeastNWidgets(1));
    expect(find.textContaining('3 张'), findsAtLeastNWidgets(1));
    expect(find.text('01 / 03'), findsOneWidget);
    expect(find.text('03 / 03'), findsOneWidget);
    expect(find.text('复制原页地址'), findsOneWidget);
    expect(find.textContaining('已到本图集末尾'), findsOneWidget);
  });

  testWidgets('视频条目不假装可内嵌，给出源站说明与复制地址', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(detail: sampleGalleryDetail(images: 1, videos: 1)),
    );

    expect(find.textContaining('内嵌播放器'), findsOneWidget);
    expect(find.text('下载'), findsOneWidget);
    expect(find.text('复制地址'), findsOneWidget);
  });

  testWidgets('图片与视频保持后端返回顺序', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(
        detail: const GalleryDetail(
          title: '混合图集',
          items: <GalleryMedia>[
            GalleryMedia(type: 'video', url: 'https://example.test/video/1'),
            GalleryMedia(
              type: 'image',
              url: 'https://example.test/image/1.jpg',
            ),
          ],
        ),
      ),
    );

    final videoY = tester.getTopLeft(find.textContaining('内嵌播放器')).dy;
    final imageY = tester.getTopLeft(find.text('01 / 01')).dy;
    expect(videoY, lessThan(imageY));
  });

  testWidgets('图片与视频按后端返回顺序交错，不把视频统一提前', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(
        detail: const GalleryDetail(
          title: '交错图集',
          items: <GalleryMedia>[
            GalleryMedia(
              type: 'image',
              url: 'https://example.test/image/1.jpg',
            ),
            GalleryMedia(type: 'video', url: 'https://example.test/video/1'),
            GalleryMedia(
              type: 'image',
              url: 'https://example.test/image/2.jpg',
            ),
          ],
        ),
      ),
    );

    final firstImageY = tester.getTopLeft(find.text('01 / 02')).dy;
    final videoY = tester.getTopLeft(find.textContaining('内嵌播放器')).dy;
    final secondImageY = tester.getTopLeft(find.text('02 / 02')).dy;
    expect(firstImageY, lessThan(videoY));
    expect(videoY, lessThan(secondImageY));
  });

  testWidgets('直链视频标明可以下载，不再提示只能回源站', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(
        detail: const GalleryDetail(
          title: '直链视频图集',
          items: <GalleryMedia>[
            GalleryMedia(
              type: 'video',
              url: 'https://example.test/video/1.mp4',
            ),
          ],
        ),
      ),
    );

    expect(find.textContaining('可下载的文件'), findsOneWidget);
    expect(find.textContaining('内嵌播放器'), findsNothing);
  });

  testWidgets('HLS 视频标明流式播放，不提示为可下载文件', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(
        detail: const GalleryDetail(
          title: 'HLS 图集',
          items: <GalleryMedia>[
            GalleryMedia(
              type: 'video',
              url: 'https://example.test/video/index.m3u8',
            ),
          ],
        ),
      ),
    );

    expect(find.textContaining('流式播放地址'), findsOneWidget);
    expect(find.textContaining('可下载的文件'), findsNothing);
  });

  testWidgets('点击 iframe 视频的下载会说明原因，而不是假装下载', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(detail: sampleGalleryDetail(images: 1, videos: 1)),
    );

    await tester.tap(find.text('下载'));
    await tester.pumpAndSettle();

    expect(find.textContaining('没有可直接保存的文件地址'), findsOneWidget);
  });

  testWidgets('详情失败展示错误、重试与返回图库', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(detailError: const CatalogException('图集来源不在白名单内')),
    );

    expect(find.text('图集来源不在白名单内'), findsOneWidget);
    expect(find.text('重试'), findsOneWidget);
    expect(find.text('返回图库'), findsOneWidget);
  });

  testWidgets('空图集给出可执行的说明', (tester) async {
    await _pumpDetail(
      tester,
      FakeGalleryRepository(
        detail: const GalleryDetail(title: '空图集', items: <GalleryMedia>[]),
      ),
    );

    expect(find.text('这组图集没有可展示的内容'), findsOneWidget);
    expect(find.text('复制原页地址'), findsAtLeastNWidgets(1));
  });
}
