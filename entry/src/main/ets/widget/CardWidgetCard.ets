const cardStorage = new LocalStorage();

@Entry(cardStorage)
@Component
struct CardWidgetCard {
  @LocalStorageProp('balanceText') balanceText: string = '¥ —';
  @LocalStorageProp('subText') subText: string = '打开 App 同步余额';

  build() {
    Column() {
      Text('玉兰卡余额')
        .fontSize(12)
        .fontColor('#5A5F66')
      Blank()
      Text(this.balanceText)
        .fontSize(26)
        .fontWeight(FontWeight.Bold)
        .fontColor('#0056A6')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
      Text(this.subText)
        .fontSize(10)
        .fontColor('#7A8088')
        .margin({ top: 4 })
        .maxLines(1)
    }
    .width('100%')
    .height('100%')
    .padding(14)
    .alignItems(HorizontalAlign.Start)
    .backgroundColor('#F6F8FC')
    .onClick(() => {
      postCardAction(this, {
        action: 'router',
        abilityName: 'EntryAbility',
        params: { targetRoute: 'Card' }
      });
    })
  }
}
