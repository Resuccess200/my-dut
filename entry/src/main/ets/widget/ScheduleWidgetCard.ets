interface WidgetCourseRow {
  dayTag: string;
  timeText: string;
  title: string;
  room: string;
  unitText: string;
  isExam: boolean;
}

const scheduleStorage = new LocalStorage();

@Entry(scheduleStorage)
@Component
struct ScheduleWidgetCard {
  @LocalStorageProp('dimension') dimension: number = 3;
  @LocalStorageProp('hasData') hasData: boolean = false;
  @LocalStorageProp('dateLabel') dateLabel: string = '';
  @LocalStorageProp('todayCountLabel') todayCountLabel: string = '';
  @LocalStorageProp('updatedAt') updatedAt: string = '';
  @LocalStorageProp('hasPrimary') hasPrimary: boolean = false;
  @LocalStorageProp('primaryBadge') primaryBadge: string = '';
  @LocalStorageProp('primaryUrgent') primaryUrgent: boolean = false;
  @LocalStorageProp('primaryActive') primaryActive: boolean = false;
  @LocalStorageProp('primaryIsExam') primaryIsExam: boolean = false;
  @LocalStorageProp('primaryCountdown') primaryCountdown: string = '';
  @LocalStorageProp('primaryTitle') primaryTitle: string = '';
  @LocalStorageProp('primaryRoom') primaryRoom: string = '';
  @LocalStorageProp('primaryTime') primaryTime: string = '';
  @LocalStorageProp('primaryUnit') primaryUnit: string = '';
  @LocalStorageProp('upcoming') upcoming: WidgetCourseRow[] = [];

  private badgeBg(): string {
    if (this.primaryIsExam) {
      return '#C62828';
    }
    if (this.primaryActive) {
      return '#0056A6';
    }
    if (this.primaryUrgent) {
      return '#D96B00';
    }
    return '#DCEBFF';
  }

  private badgeFg(): string {
    if (this.primaryIsExam || this.primaryActive || this.primaryUrgent) {
      return '#FFFFFF';
    }
    return '#0056A6';
  }

  private heroBg(): string {
    if (this.primaryIsExam) {
      return '#FFF1F0';
    }
    if (this.primaryActive) {
      return '#E5F1FF';
    }
    if (this.primaryUrgent) {
      return '#FFF4E5';
    }
    return '#FFFFFF';
  }

  private openSchedule(): void {
    postCardAction(this, {
      action: 'router',
      abilityName: 'EntryAbility',
      params: { targetRoute: this.hasData ? 'Schedule' : 'Home' }
    });
  }

  private triggerRefresh(): void {
    postCardAction(this, {
      action: 'message',
      params: { action: 'refresh' }
    });
  }

  @Builder
  private buildEmpty() {
    Column({ space: 4 }) {
      Text(this.hasData ? (this.primaryTitle || '近期暂无课程') : '还没有课表缓存')
        .fontSize(14)
        .fontWeight(FontWeight.Bold)
        .fontColor('#191C20')
        .maxLines(1)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
      Text(this.hasData ? (this.primaryRoom || '好好休息一下') : '打开 My大工 同步课表后自动展示')
        .fontSize(11)
        .fontColor('#5A616A')
        .maxLines(2)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
    }
    .width('100%')
    .layoutWeight(1)
    .justifyContent(FlexAlign.Center)
    .alignItems(HorizontalAlign.Center)
  }

  @Builder
  private buildCompact2x2() {
    Column({ space: 6 }) {
      Row({ space: 4 }) {
        Text(this.primaryBadge || '课表')
          .fontSize(10)
          .fontWeight(FontWeight.Bold)
          .fontColor(this.badgeFg())
          .backgroundColor(this.badgeBg())
          .borderRadius(8)
          .padding({ left: 6, right: 6, top: 2, bottom: 2 })
        Blank()
        if (this.primaryCountdown.length > 0) {
          Text(this.primaryCountdown)
            .fontSize(10)
            .fontWeight(FontWeight.Medium)
            .fontColor(this.primaryUrgent ? '#C75B00' : '#0056A6')
            .maxLines(1)
        }
      }
      .width('100%')

      Text(this.primaryTitle)
        .fontSize(15)
        .fontWeight(FontWeight.Bold)
        .fontColor('#141923')
        .maxLines(2)
        .textOverflow({ overflow: TextOverflow.Ellipsis })
        .width('100%')

      Column({ space: 2 }) {
        Text(this.primaryRoom)
          .fontSize(12)
          .fontWeight(FontWeight.Bold)
          .fontColor('#0056A6')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%')
        Text(this.primaryTime)
          .fontSize(11)
          .fontColor('#4D5560')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%')
      }
      .width('100%')

      Blank()

      if (this.upcoming.length > 0) {
        Row({ space: 4 }) {
          Text('下节')
            .fontSize(10)
            .fontColor('#5A616A')
            .fontWeight(FontWeight.Medium)
          Text(`${this.upcoming[0].timeText.split('-')[0]} ${this.upcoming[0].title}`)
            .fontSize(10)
            .fontColor('#2A313C')
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .layoutWeight(1)
        }
        .width('100%')
        .padding({ left: 6, right: 6, top: 4, bottom: 4 })
        .backgroundColor('#EAEEF6')
        .borderRadius(8)
      } else {
        Text(this.todayCountLabel)
          .fontSize(10)
          .fontColor('#6E7580')
          .width('100%')
      }
    }
    .width('100%')
    .layoutWeight(1)
    .alignItems(HorizontalAlign.Start)
  }

  @Builder
  private buildMedium2x4() {
    Column({ space: 7 }) {
      // 顶栏：日期周次 + 剩余节数 + 刷新
      Row({ space: 6 }) {
        Text(this.dateLabel)
          .fontSize(11)
          .fontWeight(FontWeight.Bold)
          .fontColor('#191C20')
          .maxLines(1)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .layoutWeight(1)
        if (this.todayCountLabel.length > 0) {
          Text(this.todayCountLabel)
            .fontSize(10)
            .fontColor('#0056A6')
            .fontWeight(FontWeight.Medium)
        }
        SymbolGlyph($r('sys.symbol.arrow_clockwise'))
          .fontSize(12)
          .fontColor(['#5A616A'])
          .padding(2)
          .onClick(() => this.triggerRefresh())
      }
      .width('100%')

      // 左右分栏：左 = 当前/下节课高亮，右 = 接下来课程列表
      Row({ space: 8 }) {
        Column({ space: 4 }) {
          Row({ space: 4 }) {
            Text(this.primaryBadge)
              .fontSize(10)
              .fontWeight(FontWeight.Bold)
              .fontColor(this.badgeFg())
              .backgroundColor(this.badgeBg())
              .borderRadius(8)
              .padding({ left: 6, right: 6, top: 2, bottom: 2 })
            if (this.primaryCountdown.length > 0) {
              Text(this.primaryCountdown)
                .fontSize(10)
                .fontWeight(FontWeight.Medium)
                .fontColor(this.primaryIsExam ? '#C62828' : (this.primaryUrgent ? '#C75B00' : '#0056A6'))
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .layoutWeight(1)
                .textAlign(TextAlign.End)
            }
          }
          .width('100%')

          Text(this.primaryTitle)
            .fontSize(14)
            .fontWeight(FontWeight.Bold)
            .fontColor('#141923')
            .maxLines(2)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .width('100%')

          Blank()

          Row({ space: 4 }) {
            SymbolGlyph($r('sys.symbol.map'))
              .fontSize(11)
              .fontColor(['#0056A6'])
            Text(this.primaryRoom)
              .fontSize(12)
              .fontWeight(FontWeight.Bold)
              .fontColor('#0056A6')
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
              .layoutWeight(1)
          }
          .width('100%')

          Text(`${this.primaryTime}${this.primaryUnit.length > 0 ? ` · ${this.primaryUnit}` : ''}`)
            .fontSize(10)
            .fontColor('#4D5560')
            .maxLines(1)
            .textOverflow({ overflow: TextOverflow.Ellipsis })
            .width('100%')
        }
        .width('52%')
        .height('100%')
        .padding(9)
        .borderRadius(12)
        .backgroundColor(this.heroBg())
        .alignItems(HorizontalAlign.Start)

        Column({ space: 4 }) {
          Text('接下来')
            .fontSize(10)
            .fontWeight(FontWeight.Bold)
            .fontColor('#5A616A')
            .width('100%')

          if (this.upcoming.length === 0) {
            Column() {
              Text('后续暂无课程')
                .fontSize(11)
                .fontColor('#8A929C')
            }
            .width('100%')
            .layoutWeight(1)
            .justifyContent(FlexAlign.Center)
            .alignItems(HorizontalAlign.Center)
          } else {
            ForEach(this.upcoming.slice(0, 3), (item: WidgetCourseRow) => {
              Column({ space: 1 }) {
                Row({ space: 4 }) {
                  Text(item.title)
                    .fontSize(11)
                    .fontWeight(FontWeight.Medium)
                    .fontColor(item.isExam ? '#C62828' : '#1E242E')
                    .maxLines(1)
                    .textOverflow({ overflow: TextOverflow.Ellipsis })
                    .layoutWeight(1)
                }
                .width('100%')

                Text(`${item.dayTag.length > 0 ? `${item.dayTag} ` : ''}${item.timeText.split('-')[0]} · ${item.room}`)
                  .fontSize(10)
                  .fontColor('#5A616A')
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })
                  .width('100%')
              }
              .width('100%')
              .padding({ left: 7, right: 7, top: 4, bottom: 4 })
              .borderRadius(8)
              .backgroundColor('#FFFFFF')
              .alignItems(HorizontalAlign.Start)
            })
          }
        }
        .layoutWeight(1)
        .height('100%')
        .alignItems(HorizontalAlign.Start)
      }
      .width('100%')
      .layoutWeight(1)
    }
    .width('100%')
    .layoutWeight(1)
  }

  @Builder
  private buildLarge4x4() {
    Column({ space: 10 }) {
      Row({ space: 6 }) {
        Text(this.dateLabel)
          .fontSize(13)
          .fontWeight(FontWeight.Bold)
          .fontColor('#191C20')
          .layoutWeight(1)
          .maxLines(1)
        Text(this.todayCountLabel)
          .fontSize(11)
          .fontColor('#0056A6')
          .fontWeight(FontWeight.Medium)
        SymbolGlyph($r('sys.symbol.arrow_clockwise'))
          .fontSize(13)
          .fontColor(['#5A616A'])
          .padding(2)
          .onClick(() => this.triggerRefresh())
      }
      .width('100%')

      // 当前 / 下一节课大图卡片
      Column({ space: 6 }) {
        Row({ space: 6 }) {
          Text(this.primaryBadge)
            .fontSize(11)
            .fontWeight(FontWeight.Bold)
            .fontColor(this.badgeFg())
            .backgroundColor(this.badgeBg())
            .borderRadius(9)
            .padding({ left: 8, right: 8, top: 3, bottom: 3 })
          if (this.primaryCountdown.length > 0) {
            Text(this.primaryCountdown)
              .fontSize(11)
              .fontWeight(FontWeight.Medium)
              .fontColor(this.primaryIsExam ? '#C62828' : (this.primaryUrgent ? '#C75B00' : '#0056A6'))
          }
          Blank()
          Text(this.primaryUnit)
            .fontSize(11)
            .fontColor('#5A616A')
        }
        .width('100%')

        Text(this.primaryTitle)
          .fontSize(17)
          .fontWeight(FontWeight.Bold)
          .fontColor('#141923')
          .maxLines(2)
          .textOverflow({ overflow: TextOverflow.Ellipsis })
          .width('100%')

        Row({ space: 10 }) {
          Row({ space: 4 }) {
            SymbolGlyph($r('sys.symbol.map'))
              .fontSize(13)
              .fontColor(['#0056A6'])
            Text(this.primaryRoom)
              .fontSize(13)
              .fontWeight(FontWeight.Bold)
              .fontColor('#0056A6')
              .maxLines(1)
              .textOverflow({ overflow: TextOverflow.Ellipsis })
          }
          .layoutWeight(1)

          Text(this.primaryTime)
            .fontSize(12)
            .fontWeight(FontWeight.Medium)
            .fontColor('#3D444E')
        }
        .width('100%')
      }
      .width('100%')
      .padding(12)
      .borderRadius(14)
      .backgroundColor(this.heroBg())
      .alignItems(HorizontalAlign.Start)

      // 接下来课程列表
      Column({ space: 6 }) {
        Text('接下来的课程')
          .fontSize(11)
          .fontWeight(FontWeight.Bold)
          .fontColor('#5A616A')
          .width('100%')

        if (this.upcoming.length === 0) {
          Text('接下来暂无其他课程')
            .fontSize(12)
            .fontColor('#8A929C')
            .margin({ top: 10 })
            .width('100%')
            .textAlign(TextAlign.Center)
        } else {
          ForEach(this.upcoming.slice(0, 4), (item: WidgetCourseRow) => {
            Row({ space: 8 }) {
              Column({ space: 1 }) {
                if (item.dayTag.length > 0) {
                  Text(item.dayTag)
                    .fontSize(10)
                    .fontColor('#0056A6')
                    .fontWeight(FontWeight.Medium)
                }
                Text(item.timeText.split('-')[0])
                  .fontSize(12)
                  .fontWeight(FontWeight.Bold)
                  .fontColor('#1E242E')
              }
              .width(44)
              .alignItems(HorizontalAlign.Start)

              Column({ space: 1 }) {
                Text(item.title)
                  .fontSize(13)
                  .fontWeight(FontWeight.Medium)
                  .fontColor(item.isExam ? '#C62828' : '#191C20')
                  .maxLines(1)
                  .textOverflow({ overflow: TextOverflow.Ellipsis })
                Text(`${item.timeText} · ${item.unitText}`)
                  .fontSize(10)
                  .fontColor('#68707A')
                  .maxLines(1)
              }
              .layoutWeight(1)
              .alignItems(HorizontalAlign.Start)

              Text(item.room)
                .fontSize(11)
                .fontWeight(FontWeight.Medium)
                .fontColor('#0056A6')
                .backgroundColor('#E8F1FC')
                .borderRadius(8)
                .padding({ left: 7, right: 7, top: 3, bottom: 3 })
                .maxLines(1)
                .textOverflow({ overflow: TextOverflow.Ellipsis })
                .constraintSize({ maxWidth: 108 })
            }
            .width('100%')
            .padding({ left: 10, right: 10, top: 7, bottom: 7 })
            .borderRadius(10)
            .backgroundColor('#FFFFFF')
            .alignItems(VerticalAlign.Center)
          })
        }
      }
      .width('100%')
      .layoutWeight(1)
    }
    .width('100%')
    .layoutWeight(1)
  }

  build() {
    Column() {
      if (!this.hasData || !this.hasPrimary) {
        Row() {
          Text(this.dateLabel || '当前与下节课')
            .fontSize(12)
            .fontWeight(FontWeight.Bold)
            .fontColor('#191C20')
          Blank()
          SymbolGlyph($r('sys.symbol.arrow_clockwise'))
            .fontSize(12)
            .fontColor(['#5A616A'])
            .padding(2)
            .onClick(() => this.triggerRefresh())
        }
        .width('100%')
        this.buildEmpty()
      } else if (this.dimension === 2) {
        this.buildCompact2x2()
      } else if (this.dimension === 4) {
        this.buildLarge4x4()
      } else {
        this.buildMedium2x4()
      }
    }
    .width('100%')
    .height('100%')
    .padding(12)
    .backgroundColor('#F4F7FC')
    .onClick(() => this.openSchedule())
  }
}
